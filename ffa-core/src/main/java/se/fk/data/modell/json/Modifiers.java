package se.fk.data.modell.json;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.jsontype.NamedType;

import java.util.ArrayList;
import java.util.List;

/**
 * Samlar Jackson-modulerna för modellens gemensamma representations- och livscykelregler.
 */
public class Modifiers {

    public static final SimpleModule ANNOTATED_CLASSES_MODULE =
            new SimpleModule()
                    .setSerializerModifier(new ClassSerializerModifier())
                    .setDeserializerModifier(new ClassDeserializerModifier());
    public static final SimpleModule ANNOTATED_PROPERTIES_MODULE =
            new SimpleModule()
                    .setSerializerModifier(new PropertySerializerModifier())
                    .setDeserializerModifier(new PropertyDeserializerModifier());

    private Modifiers() {
    }

    /** Samma uttryckliga typnamn används av dokument-, kopierings- och hash-mappers. */
    public static JsonMapper.Builder mapperBuilder(Class<?>... types) {
        var builder = JsonMapper.builder();
        for (Class<?> type : types)
            builder.registerSubtypes(new NamedType(type, type.getName()));
        return builder;
    }

    private static JsonMapper setupCanonicalMapper(Class<?>... types) {
        // Separat mapper utan livscykel-hooks: beräkning av en kontrollsumma får inte
        // i sin tur ändra versionen eller starta en ny livscykelserialisering.
        // Därav följer användningen av ORDER_MAP_ENTRIES_BY_KEYS nedan.
        //
        JsonMapper canonicalMapper = mapperBuilder(types)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();

        return canonicalMapper;
    }

    public static Iterable<SimpleModule> getModules(Class<?>... types) {
        List<SimpleModule> modules = new ArrayList<>();

        // Återlästa objekt får en kontrollsumma som beskriver deras ursprungstillstånd.
        JsonMapper canonicalMapper = setupCanonicalMapper(types);
        modules.add(new LifecycleAwareDeserializerModule(canonicalMapper));

        // Inför skrivning jämförs innehållet och ändrade objekts versioner stegas.
        modules.add(new LifecycleAwareSerializerModule(canonicalMapper));

        // Klassen bidrar med kontext, typ och eventuell ändringsflagga.
        modules.add(ANNOTATED_CLASSES_MODULE);

        // Fältannoteringarna styr omslag för personuppgifter, roller och belopp.
        modules.add(ANNOTATED_PROPERTIES_MODULE);

        return modules;
    }
}
