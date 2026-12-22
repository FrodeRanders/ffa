package se.fk.mimer.runtime;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import se.fk.data.modell.annotations.Context;
import se.fk.data.modell.v2.*;
import se.fk.mimer.handles.Handlaggningar;
import se.fk.mimer.handles.Yrkanden;
import se.fk.teststod.Minneslager;

import java.security.KeyPair;
import java.security.KeyPairGenerator;

import static org.junit.jupiter.api.Assertions.*;

class HandleFacadesTest {
    private static KeyPair keys;

    @BeforeAll
    static void keys() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
    }

    private static <T extends Yrkande> T withPerson(T root) {
        var role = new RollIYrkande();
        role.setAvserYrkande(root.getId());
        role.setAvserPersontyp(new Persontyp());
        root.getRollerIYrkandet().add(role);
        return root;
    }

    private Yrkanden<Yrkande> claims(Minneslager store) {
        return new Yrkanden<>(new ForvaltadeObjekt<>(Yrkande.class, store, keys.getPrivate(), keys.getPublic()));
    }

    @Test
    void generatedClaimFacadeKeepsVersionsProcessAndDeliveryReads() {
        var store = new Minneslager();
        var claims = claims(store);
        var original = withPerson(new Yrkande());
        var saved = claims.lagra("claim-process", original);

        assertEquals(0, original.getVersion());
        assertEquals(1, saved.getVersion());
        assertEquals(saved.getId(), claims.las(saved.getId()).getId());
        assertEquals(saved.getId(), claims.lasProcess("claim-process").getId());
        assertEquals(saved.getId(), claims.lasLeverans(store.lasProcess("claim-process").id().toString()).getId());
        assertEquals(1, claims.lagra(saved).getVersion());
    }

    @Test
    void handlaggningSendsOneDocumentAndVersionsItsOwnedObjects() {
        var store = new Minneslager();
        var cases = new Handlaggningar<>(new ForvaltadeObjekt<>(Handlaggning.class,
                store, keys.getPrivate(), keys.getPublic()));
        var original = new Handlaggning();
        original.setYrkande(withPerson(new Yrkande()));
        original.getUppgifter().add(new Uppgift());
        var saved = cases.lagra("case-process", original);
        String firstDelivery = store.lasProcess("case-process").id().toString();

        assertEquals(0, original.getVersion());
        assertEquals(0, original.getYrkande().getVersion());
        assertEquals(1, saved.getVersion());
        assertEquals(1, saved.getYrkande().getVersion());
        assertEquals(1, saved.getUppgifter().getFirst().getVersion());
        assertNull(store.las(saved.getYrkande().getId()));
        assertEquals(1, cases.lagra("case-process", saved).getVersion());

        saved.getYrkande().setFrom(java.time.ZonedDateTime.parse("2026-01-01T00:00:00Z"));
        var updated = cases.lagra("case-process", saved);
        assertEquals(2, updated.getVersion());
        assertEquals(2, updated.getYrkande().getVersion());
        assertEquals(1, updated.getUppgifter().getFirst().getVersion());
        assertEquals(1, cases.lasLeverans(firstDelivery).getVersion());
        assertEquals(1, cases.lasLeverans(firstDelivery).getYrkande().getVersion());
        assertThrows(IllegalStateException.class, () -> cases.lagra("case-process", saved));
    }

    @Test
    void localRootAndNestedHandleSubclassesKeepTheirAddedFields() {
        var store = new Minneslager();
        var claims = new Yrkanden<>(new ForvaltadeObjekt<>(LocalClaim.class,
                store, keys.getPrivate(), keys.getPublic()));
        var source = withPerson(new LocalClaim());
        source.local = "Lokalt innehåll";
        var claim = claims.lagra("claim-process", source);

        var cases = new Handlaggningar<>(new ForvaltadeObjekt<>(Handlaggning.class,
                store, keys.getPrivate(), keys.getPublic(), LocalClaim.class));
        var handlaggning = new Handlaggning();
        handlaggning.setYrkande(claim);
        var saved = cases.lagra("case-process", handlaggning);

        var local = assertInstanceOf(LocalClaim.class, cases.las(saved.getId()).getYrkande());
        assertEquals("Lokalt innehåll", local.local);
        local.local = "Ändrat lokalt innehåll";
        saved.setYrkande(local);
        var updated = cases.lagra("case-process", saved);
        assertEquals(2, updated.getVersion());
        assertEquals(2, updated.getYrkande().getVersion());
        assertEquals("Lokalt innehåll", claims.las(claim.getId()).local);
    }

    @Test
    void unregisteredNestedSubtypeIsRejectedBeforeStorage() {
        var store = new Minneslager();
        var cases = new Handlaggningar<>(new ForvaltadeObjekt<>(Handlaggning.class,
                store, keys.getPrivate(), keys.getPublic()));
        var source = new Handlaggning();
        source.setYrkande(withPerson(new LocalClaim()));

        assertThrows(tools.jackson.databind.exc.InvalidTypeIdException.class, () -> cases.lagra(source));
        assertNull(store.las(source.getId()));
        assertEquals(0, source.getVersion());
    }

    @Test
    void onlyDesignatedRootTypesCanBeBoundToTheSharedRuntime() {
        assertThrows(IllegalArgumentException.class, () -> new ForvaltadeObjekt<>(Ersattning.class,
                new Minneslager(), keys.getPrivate(), keys.getPublic()));
    }

    @Test
    void typedReadersRejectDocumentsFromTheOtherHandle() {
        var store = new Minneslager();
        var claims = claims(store);
        var saved = claims.lagra(withPerson(new Yrkande()));
        var cases = new Handlaggningar<>(new ForvaltadeObjekt<>(Handlaggning.class,
                store, keys.getPrivate(), keys.getPublic()));
        assertThrows(IllegalArgumentException.class, () -> cases.las(saved.getId()));
        assertThrows(IllegalArgumentException.class, () -> cases.lagra(new Handlaggning()));
    }

    @Context("https://data.fk.se/kontext/test/claim/1.0")
    public static class LocalClaim extends Yrkande {
        public String local;
    }
}
