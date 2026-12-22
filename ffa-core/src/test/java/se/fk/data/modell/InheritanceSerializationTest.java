package se.fk.data.modell;

import org.junit.jupiter.api.Test;
import se.fk.data.modell.annotations.Context;
import se.fk.data.modell.json.DeserializationSnooper;
import se.fk.data.modell.json.Modifiers;
import se.fk.data.modell.v1.*;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.NamedType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InheritanceSerializationTest {
    private static JsonMapper mapper(NamedType... subtypes) {
        return JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .addModules(Modifiers.getModules())
                .addHandler(new DeserializationSnooper())
                .registerSubtypes(subtypes)
                .build();
    }

    private static JsonMapper localMapper() {
        return mapper(
                new NamedType(LokalPerson.class, LokalPerson.class.getName()),
                new NamedType(LokalErsattning.class, LokalErsattning.class.getName())
        );
    }

    private static Yrkande localClaim() {
        var yrkande = new Yrkande("Lokalt utvidgad modell");
        var person = new LokalPerson();
        person.personnummer = "19121212-1212";
        person.lokaltNamn = "Kontaktperson";
        yrkande.person = person;
        var ersattning = new LokalErsattning();
        ersattning.typ = Ersattning.Typ.HUNDBIDRAG;
        ersattning.belopp = 1000;
        ersattning.berakningsgrund = "Lokal beräkning";
        yrkande.addProduceratResultat(ersattning);
        return yrkande;
    }

    @Test
    void officialPersonsRoundTripThroughRoleWrapper() {
        var mapper = mapper();
        for (Person person : List.of(new FysiskPerson("19121212-1212"), new JuridiskPerson("202100-5521"))) {
            var source = new Yrkande("Personreferens");
            source.person = person;

            byte[] json = mapper.writeValueAsBytes(source);
            var personNode = mapper.readTree(json).path("person");
            assertEquals("ffa:yrkanden", personNode.path("roll").asString());
            assertEquals(person.getClass().getName(), personNode.path("varde").path("@type").asString());
            var copy = mapper.readValue(json, Yrkande.class);

            assertEquals(person.getClass(), copy.person.getClass());
            if (copy.person instanceof FysiskPerson fysisk)
                assertEquals("19121212-1212", fysisk.personnummer);
            else
                assertEquals("202100-5521", ((JuridiskPerson) copy.person).orgnummer);
        }
    }

    @Test
    void allOfficialResultsRoundTripThroughAbstractCollection() {
        var mapper = mapper();
        var source = new Yrkande("Alla resultattyper");
        source.produceratResultat.addAll(List.of(new Ersattning(), new Intyg(), new Krav(),
                new RattenTillPeriod(), new BedomdArbetsformaga()));

        byte[] json = mapper.writeValueAsBytes(source);
        var resultNodes = mapper.readTree(json).path("producerat_resultat");
        var copy = mapper.readValue(json, Yrkande.class);

        assertEquals(source.produceratResultat.stream().map(Object::getClass).toList(),
                copy.produceratResultat.stream().map(Object::getClass).toList());
        int index = 0;
        for (ProduceratResultat result : copy.produceratResultat) {
            assertEquals(result.getClass().getName(), resultNodes.path(index++).path("@type").asString());
            assertEquals(1, result.getVersion());
        }
    }

    @Test
    void registeredLocalSubclassesPreserveInheritedAndAddedFields() {
        var mapper = localMapper();
        byte[] json = mapper.writeValueAsBytes(localClaim());

        var copy = mapper.readValue(json, Yrkande.class);
        var person = assertInstanceOf(LokalPerson.class, copy.person);
        var result = assertInstanceOf(LokalErsattning.class, copy.produceratResultat.iterator().next());

        assertEquals("19121212-1212", person.personnummer);
        assertEquals("Kontaktperson", person.lokaltNamn);
        assertEquals(Ersattning.Typ.HUNDBIDRAG, result.typ);
        assertEquals(1000, result.belopp);
        assertEquals("Lokal beräkning", result.berakningsgrund);
        var root = mapper.readTree(json);
        assertEquals(LokalPerson.class.getName(), root.path("person").path("varde").path("@type").asString());
        assertEquals(LokalErsattning.class.getName(), root.path("producerat_resultat").path(0).path("@type").asString());
    }

    @Test
    void localResultChangesParticipateInLifecycleVersioning() {
        var mapper = localMapper();
        var copy = mapper.readValue(mapper.writeValueAsBytes(localClaim()), Yrkande.class);
        var result = assertInstanceOf(LokalErsattning.class, copy.produceratResultat.iterator().next());
        assertEquals(1, copy.getVersion());
        assertEquals(1, result.getVersion());

        var unchanged = mapper.readTree(mapper.writeValueAsBytes(copy));
        assertEquals(1, copy.getVersion());
        assertEquals(1, result.getVersion());
        assertFalse(unchanged.has("__attention"));
        assertFalse(unchanged.path("producerat_resultat").path(0).has("__attention"));

        result.berakningsgrund = "Uppdaterad lokal beräkning";
        var changed = mapper.readTree(mapper.writeValueAsBytes(copy));
        assertEquals(2, copy.getVersion());
        assertEquals(2, result.getVersion());
        assertTrue(changed.path("__attention").asBoolean());
        assertTrue(changed.path("producerat_resultat").path(0).path("__attention").asBoolean());
    }

    @Test
    void localSubtypeRegistrationsBelongToTheirMapper() {
        var local = localMapper();
        byte[] json = local.writeValueAsBytes(localClaim());
        var root = local.readTree(json);
        var unconfigured = mapper();

        assertThrows(InvalidTypeIdException.class, () -> unconfigured.treeToValue(
                root.path("person").path("varde"), Person.class));
        assertThrows(InvalidTypeIdException.class, () -> unconfigured.treeToValue(
                root.path("producerat_resultat").path(0), ProduceratResultat.class));
    }

    @Test
    void unknownMissingAndIncompatibleTypeIdsAreRejected() {
        var mapper = localMapper();
        assertThrows(InvalidTypeIdException.class, () -> mapper.readValue(
                "{\"@type\":\"java.lang.Runtime\"}", Person.class));
        assertThrows(InvalidTypeIdException.class, () -> mapper.readValue("{}", Person.class));
        assertThrows(InvalidTypeIdException.class, () -> mapper.readValue("{}", ProduceratResultat.class));
        assertThrows(InvalidTypeIdException.class, () -> mapper.readValue(
                "{\"@type\":\"se.fk.data.modell.v1.Ersattning\"}", Person.class));
        assertThrows(InvalidTypeIdException.class, () -> mapper.readValue(
                "{\"@type\":\"se.fk.data.modell.v1.JuridiskPerson\"}", FysiskPerson.class));
    }

    @Context("https://data.fk.se/kontext/lokal/person/1.0")
    public static class LokalPerson extends FysiskPerson {
        public String lokaltNamn;
    }

    @Context("https://data.fk.se/kontext/lokal/ersattning/1.0")
    public static class LokalErsattning extends Ersattning {
        public String berakningsgrund;
    }
}
