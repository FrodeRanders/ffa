package se.fk.data.modell;

import org.junit.jupiter.api.Test;
import se.fk.data.modell.annotations.Context;
import se.fk.data.modell.json.DeserializationSnooper;
import se.fk.data.modell.json.Modifiers;
import se.fk.data.modell.v2.*;
import se.fk.mimer.runtime.ModellCodec;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.NamedType;

import static org.junit.jupiter.api.Assertions.*;

class GeneratedModelSerializationTest {
    @Test
    void generatedAbstractHierarchiesResolveTheirConcreteTypes() {
        var codec = ModellCodec.instance();
        var compensation = new Ersattning();
        byte[] json = codec.serialize(compensation);
        assertInstanceOf(Ersattning.class, codec.deserialize(json, SakfragaStallningstagande.class));
        assertInstanceOf(Ersattning.class, codec.deserialize(json, SakfragaIHandlaggningen.class));
        assertInstanceOf(InkomstAvTjanst.class, codec.deserialize(codec.serialize(new InkomstAvTjanst()), Inkomst.class));
        assertInstanceOf(Folkbokforingsadress.class, codec.deserialize(codec.serialize(new Folkbokforingsadress()), Adress.class));
        assertInstanceOf(Uppgift.class, codec.deserialize(codec.serialize(new Uppgift()), Basuppgift.class));
    }

    @Test
    void handlaggningCanRoundTripAsAModelWithoutAStorageFacade() {
        var codec = ModellCodec.instance();
        var source = new Handlaggning();
        source.setYrkande(new Yrkande());
        source.getUppgifter().add(new Uppgift());
        source.getUppgifter().add(new Tjansteanteckning());

        var copy = codec.deserialize(codec.serialize(source), Handlaggning.class);

        assertEquals(source.getId(), copy.getId());
        assertEquals(1, copy.getVersion());
        assertEquals(1, copy.getYrkande().getVersion());
        assertInstanceOf(Uppgift.class, copy.getUppgifter().get(0));
        assertInstanceOf(Tjansteanteckning.class, copy.getUppgifter().get(1));
        codec.serialize(copy);
        assertEquals(1, copy.getVersion());
        assertEquals(1, copy.getUppgifter().getFirst().getVersion());
    }

    @Test
    void everyAnnotatedPersonFieldUsesItsWrapper() {
        var codec = ModellCodec.instance();
        var source = new FysiskPerson();
        source.setId("19121212-1212");
        source.setFornamn("Demo");
        source.setEfternamn("Person");
        byte[] json = codec.serialize(source);
        var root = JsonMapper.builder().build().readTree(json);
        assertEquals("19121212-1212", root.path("id").path("varde").asString());
        assertEquals("Demo", root.path("fornamn").path("varde").asString());
        assertEquals("Person", root.path("efternamn").path("varde").asString());
        var copy = codec.deserialize(json, FysiskPerson.class);
        assertEquals(source.getId(), copy.getId());
        assertEquals(source.getFornamn(), copy.getFornamn());
        assertEquals(source.getEfternamn(), copy.getEfternamn());
    }

    @Test
    void localSubtypeRegistrationPreservesAddedFieldsAndAutomaticVersions() {
        var mapper = JsonMapper.builder().addModules(Modifiers.getModules())
                .addHandler(new DeserializationSnooper())
                .registerSubtypes(new NamedType(LokalErsattning.class, LokalErsattning.class.getName()))
                .build();
        var source = new Yrkande();
        var result = new LokalErsattning();
        result.setErsattningsBelopp(1000);
        result.lokalGrund = "Hundutställning";
        source.getAvserSakfragaStallningstagande().add(result);

        var copy = mapper.readValue(mapper.writeValueAsBytes(source), Yrkande.class);
        var local = assertInstanceOf(LokalErsattning.class, copy.getAvserSakfragaStallningstagande().getFirst());
        assertEquals("Hundutställning", local.lokalGrund);
        mapper.writeValueAsBytes(copy);
        assertEquals(1, copy.getVersion());
        assertEquals(1, local.getVersion());
        local.lokalGrund = "Hundutställning inklusive bad";
        mapper.writeValueAsBytes(copy);
        assertEquals(2, copy.getVersion());
        assertEquals(2, local.getVersion());
    }

    @Test
    void generatedResolversRejectUnregisteredTypes() {
        assertThrows(InvalidTypeIdException.class, () -> ModellCodec.instance().deserialize(
                "{\"@type\":\"java.lang.Runtime\"}", SakfragaStallningstagande.class));
    }

    @Test
    void sakfragaBranchesRoundTripTogetherThroughTheAbstractCollection() {
        var codec = ModellCodec.instance();
        var source = new Yrkande();
        source.getAvserSakfragaStallningstagande().addAll(java.util.List.of(
                new Ersattning(), new RattenTillPeriod(), new Betalningsbelopp(), new StallningstagenInkomst()));
        var copy = codec.deserialize(codec.serialize(source), Yrkande.class);
        assertEquals(source.getAvserSakfragaStallningstagande().stream().map(Object::getClass).toList(),
                copy.getAvserSakfragaStallningstagande().stream().map(Object::getClass).toList());
        for (var result : copy.getAvserSakfragaStallningstagande()) assertEquals(1, result.getVersion());
    }

    @Test
    void subtypeRegistrationsStayLocalToTheConfiguredMapper() {
        var local = Modifiers.mapperBuilder(LokalErsattning.class).addModules(Modifiers.getModules(LokalErsattning.class))
                .addHandler(new DeserializationSnooper()).build();
        var source = new Yrkande();
        source.getAvserSakfragaStallningstagande().add(new LokalErsattning());
        byte[] json = local.writeValueAsBytes(source);
        assertThrows(InvalidTypeIdException.class, () -> ModellCodec.instance().deserialize(json, Yrkande.class));
        assertThrows(InvalidTypeIdException.class, () -> ModellCodec.instance().deserialize(
                "{\"@type\":\"se.fk.data.modell.v2.InkomstAvTjanst\"}", SakfragaStallningstagande.class));
        assertThrows(InvalidTypeIdException.class, () -> ModellCodec.instance().deserialize("{}", SakfragaStallningstagande.class));
    }

    @Test
    void addingANewOwnedResultIncrementsTheRootAndStartsTheResultAtOne() {
        var codec = ModellCodec.instance();
        var source = codec.deserialize(codec.serialize(new Yrkande()), Yrkande.class);
        var result = new Ersattning();
        source.getAvserSakfragaStallningstagande().add(result);
        codec.serialize(source);
        assertEquals(2, source.getVersion());
        assertEquals(1, result.getVersion());
        var unchanged = JsonMapper.builder().build().readTree(codec.serialize(source));
        assertEquals(2, source.getVersion());
        assertEquals(1, result.getVersion());
        assertFalse(unchanged.has("__attention"));
        assertFalse(unchanged.path("avserSakfragaStallningstagande").path(0).has("__attention"));
    }

    @Context("https://data.fk.se/kontext/hundbidrag/ersattning/1.0")
    public static class LokalErsattning extends Ersattning {
        public String lokalGrund;
    }
}
