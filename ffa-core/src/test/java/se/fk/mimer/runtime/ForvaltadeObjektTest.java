package se.fk.mimer.runtime;

import org.junit.jupiter.api.Test;
import se.fk.data.modell.utils.SignatureUtils;
import se.fk.teststod.Minneslager;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.ZonedDateTime;
import se.fk.data.modell.v2.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifierar objektgränsens kontrakt från förmånens perspektiv.
 * Testerna öppnar lagringsadaptern enbart för att simulera fel och historiska dokument.
 */
class ForvaltadeObjektTest {
    private static final KeyPair KEYS = nycklar();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static KeyPair nycklar() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ZonedDateTime dag(int day) {
        return java.time.LocalDate.of(2026, 1, day).atStartOfDay(java.time.ZoneOffset.UTC);
    }

    private static Yrkande yrkande() {
        var y = new Yrkande();
        y.setFrom(dag(1));
        var role = new RollIYrkande();
        role.setAvserYrkande(y.getId());
        role.setAvserPersontyp(new Persontyp());
        y.getRollerIYrkandet().add(role);

        var e = new Ersattning();
        e.setBeloppsTyp(Beloppstyper.GRUNDBELOPP);
        e.setErsattningsBelopp(1000);
        y.getAvserSakfragaStallningstagande().add(e);

        var b = new Beslut();
        b.setBeslutsDatum(dag(1));
        y.getAvserBeslut().add(b);
        return y;
    }

    private static LagratDokument signera(byte[] json) {
        return new LagratDokument(json, SignatureUtils.sign(json, KEYS.getPrivate()));
    }

    private ForvaltadeObjekt<Yrkande> repository(Dokumentlager store) {
        return new ForvaltadeObjekt<>(Yrkande.class, store, KEYS.getPrivate(), KEYS.getPublic());
    }

    @Test
    void cachemissForSpecifikLeveransBevararHistorisktTillstand() {
        var backend = new Minneslager();
        var original = repository(backend).lagra("process", yrkande());
        var first = backend.lasProcess("process");
        ((Ersattning) original.getAvserSakfragaStallningstagande().getFirst()).setErsattningsBelopp(1500);
        repository(backend).lagra("process", original);
        var cache = new Minneslager();
        var repo = new ForvaltadeObjekt<>(Yrkande.class, cache, backend, KEYS.getPrivate(), KEYS.getPublic());
        assertEquals(1, repo.lasLeverans(first.id().toString()).getVersion());
        assertEquals(first.id(), cache.lasLeverans(first.id()).id());
        assertArrayEquals(first.dokument().json(), cache.lasLeverans(first.id()).dokument().json());
    }

    @Test
    void cachemissAterstallerVerifieratBackenddataUtanNyLeverans() {
        var backend = new Minneslager();
        var original = repository(backend).lagra("process", yrkande());
        var delivery = backend.lasProcess("process");
        var cache = new Minneslager() {
            @Override
            public synchronized void lagra(Dataleverans d) {
                throw new AssertionError("Återställning får inte publicera en ny leverans");
            }
        };
        var repo = new ForvaltadeObjekt<>(Yrkande.class, cache, backend, KEYS.getPrivate(), KEYS.getPublic());
        assertEquals(original.getId(), repo.lasProcess("process").getId());
        assertEquals(delivery.id(), cache.lasProcess("process").id());
        assertArrayEquals(delivery.dokument().json(), cache.las(original.getId()).json());
        assertEquals(original.getVersion(), repo.lasLeverans(delivery.id().toString()).getVersion());
    }

    @Test
    void aterstalltTillstandKanUppdaterasOchLokalNyareVersionHarForetrade() {
        var backend = new Minneslager();
        var original = repository(backend).lagra("process", yrkande());
        var cache = new Minneslager();
        var repo = new ForvaltadeObjekt<>(Yrkande.class, cache, backend, KEYS.getPrivate(), KEYS.getPublic());
        var loaded = repo.las(original.getId());
        ((Ersattning) loaded.getAvserSakfragaStallningstagande().getFirst()).setErsattningsBelopp(1400);
        var updated = repo.lagra("process", loaded);
        cache.aterstall(backend.lasProcess("process"));
        assertEquals(updated.getVersion(), repo.lasProcess("process").getVersion());
        assertEquals(1400, ((Ersattning) repo.lasProcess("process").getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());
    }

    @Test
    void ogiltigSignaturEllerFelaktigBackendmetadataFarInteAterstallas() {
        var backend = new Minneslager();
        repository(backend).lagra("process", yrkande());
        var original = backend.lasProcess("process");
        for (var invalid : java.util.List.of(
                new Dataleverans(original.id(), "process", original.objektId(), 0, original.objektVersion(), original.skapad(),
                        new LagratDokument(original.dokument().json(), new byte[]{0})),
                new Dataleverans(original.id(), "fel-process", original.objektId(), 0, original.objektVersion(), original.skapad(), original.dokument()),
                new Dataleverans(original.id(), "process", original.objektId(), 0, original.objektVersion() + 1, original.skapad(), original.dokument()))) {
            var source = new Minneslager() {
                @Override
                public Dataleverans lasProcess(String id) {
                    return invalid;
                }
            };
            var cache = new Minneslager();
            var repo = new ForvaltadeObjekt<>(Yrkande.class, cache, source, KEYS.getPrivate(), KEYS.getPublic());
            assertThrows(RuntimeException.class, () -> repo.lasProcess("process"));
            assertNull(cache.lasProcess("process"));
        }
    }

    @Test
    void lagringAterlasningAndringOchOförandratTillstand() {
        var store = new Minneslager();
        var repo = repository(store);
        var original = yrkande();

        var saved = repo.lagra(original);

        assertEquals(0, original.getVersion());
        assertEquals(1, saved.getVersion());
        assertEquals(1, saved.getAvserBeslut().getFirst().getVersion());
        assertEquals(1, saved.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(se.fk.mimer.migration.MimerMigrations.CURRENT, JSON.readTree(store.las(saved.getId()).json()).path("mimer:schemaVersion").intValue());

        saved = repo.las(saved.getId());
        ((Ersattning) saved.getAvserSakfragaStallningstagande().getFirst()).setErsattningsBelopp(1200);

        var updated = repo.lagra(saved);

        assertEquals(1, saved.getVersion());
        assertEquals(2, updated.getVersion());
        assertEquals(2, updated.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1, updated.getAvserBeslut().getFirst().getVersion());
        assertEquals(1200, ((Ersattning) repo.las(updated.getId()).getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());

        // En ny lagring utan verksamhetsändring ska inte markera några objekt som ändrade.
        var unchanged = repo.lagra(updated);
        assertEquals(2, unchanged.getVersion());
        assertEquals(2, unchanged.getAvserSakfragaStallningstagande().getFirst().getVersion());
        var json = JSON.readTree(store.las(unchanged.getId()).json());
        assertFalse(json.has("__attention"));
        assertFalse(json.path("avserBeslut").path(0).has("__attention"));
        assertFalse(json.path("avserSakfragaStallningstagande").get(0).has("__attention"));
    }

    @Test
    void nyttResultatFarEgenVersion() {
        var repo = repository(new Minneslager());
        var saved = repo.lagra(yrkande());
        var nytt = new Ersattning();
        nytt.setBeloppsTyp(Beloppstyper.GRUNDBELOPP);
        nytt.setErsattningsBelopp(200);
        saved.getAvserSakfragaStallningstagande().add(nytt);
        var updated = repo.lagra(saved);
        assertEquals(2, updated.getVersion());
        assertEquals(1, updated.getAvserSakfragaStallningstagande().stream().skip(1).findFirst().orElseThrow().getVersion());
    }

    @Test
    void manipuleratDokumentAvvisasForeBindning() {
        var store = new Minneslager();
        var repo = repository(store);
        var saved = repo.lagra(yrkande());
        var doc = store.las(saved.getId());

        // Ändra giltig JSON utan att uppdatera signaturen, som vid manipulation i transport eller lager.
        byte[] tampered = new String(doc.json(), StandardCharsets.UTF_8).replace("1000.0", "9000.0").getBytes(StandardCharsets.UTF_8);
        assertFalse(java.util.Arrays.equals(doc.json(), tampered));
        store.lagra(saved.getId(), new LagratDokument(tampered, doc.signatur()));
        assertThrows(IllegalStateException.class, () -> repo.las(saved.getId()));
    }

    @Test
    void kanoniseringAccepterarFormateringMenAvvisarInnehallsandring() {
        byte[] original = "{\"belopp\":1000,\"typ\":\"HUNDBIDRAG\"}".getBytes(StandardCharsets.UTF_8);
        byte[] formatted = "{ \"typ\": \"HUNDBIDRAG\", \"belopp\": 1000 }".getBytes(StandardCharsets.UTF_8);
        byte[] signature = SignatureUtils.sign(original, KEYS.getPrivate());

        assertTrue(SignatureUtils.verify(formatted, signature, KEYS.getPublic()));
        assertFalse(SignatureUtils.verify(new String(formatted, StandardCharsets.UTF_8)
                .replace("1000", "9000").getBytes(StandardCharsets.UTF_8), signature, KEYS.getPublic()));
    }

    @Test
    void annanNyckelArInteBetrodd() {
        var store = new Minneslager();
        var saved = repository(store).lagra(yrkande());
        var wrong = new ForvaltadeObjekt<>(Yrkande.class, store, KEYS.getPrivate(), nycklar().getPublic());
        assertThrows(IllegalStateException.class, () -> wrong.las(saved.getId()));
    }

    @Test
    void historisktSigneratFormatMigrerasUtanAttOriginaletAndras() throws Exception {
        byte[] historic;
        try (var input = getClass().getResourceAsStream("/fixtures/yrkande-v0.json")) {
            historic = input.readAllBytes();
        }
        var store = new Minneslager();
        store.lagra("yrkande-historiskt", signera(historic));
        var repo = repository(store);
        var loaded = repo.las("yrkande-historiskt");
        assertEquals(3, loaded.getVersion());
        assertEquals(2, loaded.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1000, ((Ersattning) loaded.getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());

        // Migreringen måste lämna de ursprungliga signerade byten i lagret intakta.
        assertArrayEquals(historic, store.las(loaded.getId()).json());

        // Först vid nästa lagring skrivs det aktuella formatet; verksamhetsversionen behålls.
        var saved = repo.lagra(loaded);
        assertEquals(3, saved.getVersion());
        var current = JSON.readTree(store.las(saved.getId()).json());
        assertEquals(se.fk.mimer.migration.MimerMigrations.CURRENT, current.path("mimer:schemaVersion").intValue());
        assertFalse(current.has("producerade_resultat"));
        assertTrue(current.has("avserSakfragaStallningstagande"));
    }

    @Test
    void framtidaFormatOchFelTypAvvisasAvenMedGiltigSignatur() {
        var store = new Minneslager();
        var repo = repository(store);
        var saved = repo.lagra(yrkande());
        var root = (tools.jackson.databind.node.ObjectNode) JSON.readTree(store.las(saved.getId()).json());
        root.put("mimer:schemaVersion", 99);
        store.lagra(saved.getId(), signera(JSON.writeValueAsBytes(root)));
        assertThrows(IllegalArgumentException.class, () -> repo.las(saved.getId()));
        root.put("mimer:schemaVersion", 1);
        root.put("@type", "se.fk.data.modell.v2.Beslut");
        store.lagra(saved.getId(), signera(JSON.writeValueAsBytes(root)));
        assertThrows(IllegalArgumentException.class, () -> repo.las(saved.getId()));
    }

    @Test
    void tvetydigMigreringAvvisas() {
        var root = (tools.jackson.databind.node.ObjectNode) JSON.readTree("{\"producerade_resultat\": [], \"producerat_resultat\": []}");
        assertThrows(IllegalArgumentException.class, () -> se.fk.mimer.migration.MimerMigrations.migrate(root));
    }

    @Test
    void processlasningGerSenasteTillstandOchLeveranslasningBevararHistoriken() {
        var store = new Minneslager();
        var repo = repository(store);
        var original = yrkande();
        assertThrows(IllegalArgumentException.class, () -> repo.lagra(" ", original));
        assertEquals(0, original.getVersion());

        var first = repo.lagra("process-17", original);
        var firstDelivery = store.lasProcess("process-17");
        first.setFrom(dag(2));
        var second = repo.lagra("process-17", first);
        var secondDelivery = store.lasProcess("process-17");

        assertNotEquals(firstDelivery.id(), secondDelivery.id());
        assertEquals(7, firstDelivery.id().version());
        assertEquals(7, secondDelivery.id().version());
        assertEquals(1, repo.lasLeverans(firstDelivery.id().toString()).getVersion());
        assertEquals(second.getVersion(), repo.lasProcess("process-17").getVersion());
        assertEquals(dag(2), repo.lasProcess("process-17").getFrom());
    }

    @Test
    void signaturenVerifierasInnanMigreringsreglernaKors() throws Exception {
        byte[] historic;
        try (var input = getClass().getResourceAsStream("/fixtures/yrkande-v0.json")) {
            historic = input.readAllBytes();
        }
        byte[] signature = SignatureUtils.sign(historic, KEYS.getPrivate());
        var altered = (tools.jackson.databind.node.ObjectNode) JSON.readTree(historic);
        // Migreringen skulle avvisa de dubbla beloppsfälten, men signaturfelet ska upptäckas först.
        ((tools.jackson.databind.node.ObjectNode) altered.path("avserSakfragaStallningstagande").path(0)
                .path("ersattningsBelopp")).put("varde", 42);
        var store = new Minneslager();
        store.lagra("yrkande-historiskt", new LagratDokument(JSON.writeValueAsBytes(altered), signature));

        var error = assertThrows(IllegalStateException.class, () -> repository(store).las("yrkande-historiskt"));

        assertEquals("Dokumentets signatur är ogiltig", error.getMessage());
    }

    @Test
    void ogiltigModellLagrasInte() {
        var store = new Minneslager();
        var repo = repository(store);
        var y = yrkande();
        y.getRollerIYrkandet().getFirst().setAvserPersontyp(null);
        assertThrows(IllegalArgumentException.class, () -> repo.lagra(y));
        assertNull(store.las(y.getId()));
        assertEquals(0, y.getVersion());
        y.getRollerIYrkandet().getFirst().setAvserPersontyp(new Persontyp());
        ((Ersattning) y.getAvserSakfragaStallningstagande().getFirst()).setErsattningsBelopp(Double.NaN);
        assertThrows(IllegalArgumentException.class, () -> repo.lagra(y));
        ((Ersattning) y.getAvserSakfragaStallningstagande().getFirst()).setErsattningsBelopp(1000);
        y.getAvserSakfragaStallningstagande().add(y.getAvserSakfragaStallningstagande().getFirst());
        assertThrows(IllegalArgumentException.class, () -> repo.lagra(y));
    }

    @Test
    void lagringsfelAndrarInteOriginaletsLivscykel() {
        // Felet inträffar efter att representationen förberetts, vid själva lagringsanropet.
        Dokumentlager failing = new Minneslager() {
            public LagratDokument las(String id) {
                return null;
            }

            public void lagra(String id, LagratDokument doc) {
                throw new IllegalStateException("Lagringen misslyckades");
            }
        };
        var repo = repository(failing);
        var y = yrkande();
        assertThrows(IllegalStateException.class, () -> repo.lagra(y));
        assertEquals(0, y.getVersion());
        assertEquals(0, y.getAvserBeslut().getFirst().getVersion());
        assertEquals(0, y.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1, repository(new Minneslager()).lagra(y).getVersion());
    }

    @Test
    void inaktuellVersionKanInteSkrivaOverSenareTillstand() {
        var repo = repository(new Minneslager());
        var saved = repo.lagra(yrkande());
        var stale = repo.las(saved.getId());
        saved.setFrom(dag(2));
        repo.lagra(saved);
        stale.setFrom(dag(3));
        assertThrows(IllegalStateException.class, () -> repo.lagra(stale));
        assertEquals(dag(2), repo.las(saved.getId()).getFrom());
        assertEquals(1, stale.getVersion());
    }

    @Test
    void representationensBytearrayerKanInteAndrasViaReferenser() {
        byte[] bytes = {1};
        var doc = new LagratDokument(bytes, bytes);
        bytes[0] = 9;
        doc.json()[0] = 8;
        doc.signatur()[0] = 7;
        assertEquals(1, doc.json()[0]);
        assertEquals(1, doc.signatur()[0]);
    }
}
