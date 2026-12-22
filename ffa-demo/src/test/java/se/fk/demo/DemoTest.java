package se.fk.demo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import se.fk.data.modell.utils.SignatureUtils;
import se.fk.data.modell.v2.Ersattning;
import se.fk.hundbidrag.Applikation;
import se.fk.hundbidrag.modell.YrkandeOmHundbidrag;
import se.fk.mimer.runtime.ForvaltadeObjekt;
import se.fk.mimer.handles.Yrkanden;
import se.fk.mimer.runtime.LagratDokument;
import se.fk.teststod.Minneslager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifierar förmånsutvidgningen genom den förvaltade gränsen och demoflödet med en lagringsadapter för test.
 */
class DemoTest {
    @TempDir
    Path temp;

    @Test
    void formanensUtvidgningOchBeslutAterlasas() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        var repository = new Yrkanden<>(new ForvaltadeObjekt<>(YrkandeOmHundbidrag.class, new Minneslager(), keys.getPrivate(), keys.getPublic()));

        var result = new Applikation(repository).handlagg();
        var loaded = repository.las(result.getId());

        assertEquals("Collie", loaded.ras);
        assertEquals(2, loaded.getVersion());
        assertEquals(2, loaded.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1, loaded.getAvserBeslut().getFirst().getVersion());
        assertEquals(1200, ((Ersattning) loaded.getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());
    }

    @Test
    void demoflodeExporterarUnderlag() throws Exception {
        Path output = temp.resolve("demo.json");

        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        Demo.kor(output, new Minneslager(), generator.generateKeyPair());

        assertTrue(Files.readString(output).contains("avserSakfragaStallningstagande"));
    }

    @Test
    void oforandradGenereradGrafBehallerVersionerOchPersonandringUpptacks() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        var repository = new Yrkanden<>(new ForvaltadeObjekt<>(YrkandeOmHundbidrag.class, new Minneslager(), keys.getPrivate(), keys.getPublic()));
        var source = new Applikation(repository).handlagg();
        var saved = repository.lagra(source);
        var person = saved.getRollerIYrkandet().getFirst().getAvserPersontyp();

        assertEquals(2, saved.getVersion());
        assertEquals(2, saved.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1, saved.getAvserBeslut().getFirst().getVersion());
        assertEquals(1, saved.getAvserBeslut().getFirst().getBeslutsrader().getFirst().getVersion());
        assertEquals(1, saved.getAvserBeslut().getFirst().getBeslutsrader().getFirst().getBeslutsutfallstyp().getVersion());
        assertEquals(1, person.getVersion());
        person.getFysiskPerson().setFornamn("Ändrat namn");
        var updated = repository.lagra(saved);

        assertEquals(3, updated.getVersion());
        assertEquals(2, updated.getRollerIYrkandet().getFirst().getAvserPersontyp().getVersion());
        assertEquals(2, updated.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertEquals(1, updated.getAvserBeslut().getFirst().getVersion());
        assertEquals(2, saved.getVersion());
        assertEquals(1, person.getVersion());
    }

    @Test
    void historisktDemoUnderlagMigrerasForeBindningOchSignerasOmVidLagring() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        byte[] historic;
        try (var input = Demo.class.getResourceAsStream("/yrkande-v0.json")) {
            historic = input.readAllBytes();
        }
        var store = new Minneslager();
        var original = new LagratDokument(historic, SignatureUtils.sign(historic, keys.getPrivate()));
        store.lagra("yrkande-historiskt", original);
        var repository = new Yrkanden<>(new ForvaltadeObjekt<>(YrkandeOmHundbidrag.class, store, keys.getPrivate(), keys.getPublic()));

        var loaded = repository.las("yrkande-historiskt");

        assertEquals("Collie", loaded.ras);
        assertEquals(3, loaded.getVersion());
        assertEquals(1000, ((Ersattning) loaded.getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());
        assertArrayEquals(historic, store.las(loaded.getId()).json());

        var saved = repository.lagra(loaded);
        var current = store.las(saved.getId());
        assertEquals(3, saved.getVersion());
        assertEquals(2, saved.getAvserSakfragaStallningstagande().getFirst().getVersion());
        assertFalse(Arrays.equals(historic, current.json()));
        assertTrue(SignatureUtils.verify(current.json(), current.signatur(), keys.getPublic()));
        assertEquals(1000, ((Ersattning) repository.las(saved.getId()).getAvserSakfragaStallningstagande().getFirst()).getErsattningsBelopp());
    }
}
