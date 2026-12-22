package se.fk.rimfrost.modellverktyg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModelGenerationTest {
    @TempDir Path temp;

    private JavaGenerator generator() throws Exception {
        Path model = Path.of("../model");
        return new JavaGenerator(new SdlFrontend().read(List.of(model.resolve("rimfrost.graphqls"))),
                JavaProfile.read(model.resolve("java.json")), JavaGenerator.defaultTemplates());
    }

    @Test
    void fullModelGeneratesTypedFacadesAndKeepsPocLifecycle() throws Exception {
        var files = generator().render();
        assertEquals(139, files.keySet().stream().filter(n -> n.endsWith(".java")).count());
        String claim = files.get("se/fk/data/modell/v2/Yrkande.java");
        assertTrue(claim.contains("extends se.fk.data.modell.base.Livscykelhanterad"));
        assertFalse(claim.contains("private java.lang.String id;"));
        assertFalse(claim.contains("private int version;"));
        assertTrue(files.get("model-manifest.json").contains("\"handles\" : [ \"Handlaggning\", \"Yrkande\" ]"));
        assertTrue(files.keySet().stream().noneMatch(n -> n.contains("Forvaltade") || n.endsWith("Livscykelhanterad.java")));
        assertTrue(files.get("se/fk/mimer/handles/Yrkanden.java").contains("T extends se.fk.data.modell.v2.Yrkande"));
        assertTrue(files.get("se/fk/mimer/handles/Handlaggningar.java").contains("T extends se.fk.data.modell.v2.Handlaggning"));
        assertFalse(files.containsKey("se/fk/mimer/handles/ErsattningHandle.java"));
        assertTrue(claim.contains("@se.fk.data.modell.annotations.Handle"));
        String base = files.get("se/fk/data/modell/v2/SakfragaStallningstagande.java");
        assertTrue(base.contains("JsonSubTypes.Type(value = se.fk.data.modell.v2.Ersattning.class"));
        assertTrue(base.contains("JsonTypeInfo.Id.NAME"));
        assertTrue(files.get("se/fk/data/modell/v2/Ersattning.java").contains("@se.fk.data.modell.annotations.Belopp"));
        for (String code : files.values()) {
            assertFalse(code.contains("import graphql."));
            assertFalse(code.contains("import org.stringtemplate."));
        }
    }

    @Test
    void regenerationIsDeterministicAndKeepsHandWrittenExtensions() throws Exception {
        var generator = generator();
        generator.generate(temp);
        String before = Files.readString(temp.resolve(".rimfrost-modelgen.json"));
        Files.writeString(temp.resolve("LocalExtension.java"), "// handskriven förfining");
        generator.generate(temp);
        assertEquals(before, Files.readString(temp.resolve(".rimfrost-modelgen.json")));
        assertEquals("// handskriven förfining", Files.readString(temp.resolve("LocalExtension.java")));
    }

    @Test
    void editedGeneratedFilesAbortBeforeAnyOtherFileIsWritten() throws Exception {
        var generator = generator();
        generator.generate(temp);
        Path claim = temp.resolve("se/fk/data/modell/v2/Yrkande.java");
        Files.writeString(claim, "handändrad");
        String manifest = Files.readString(temp.resolve(".rimfrost-modelgen.json"));
        assertThrows(java.io.IOException.class, () -> generator.generate(temp));
        assertEquals("handändrad", Files.readString(claim));
        assertEquals(manifest, Files.readString(temp.resolve(".rimfrost-modelgen.json")));
    }

    @Test
    void staleGeneratedFilesAreRemovedAndUnownedConflictsRejected() throws Exception {
        GeneratedFiles.write(temp, Map.of("Before.java", "generated"));
        Files.writeString(temp.resolve("Manual.java"), "manual");
        GeneratedFiles.write(temp, Map.of("After.java", "generated"));
        assertFalse(Files.exists(temp.resolve("Before.java")));
        assertEquals("manual", Files.readString(temp.resolve("Manual.java")));
        assertThrows(java.io.IOException.class, () -> GeneratedFiles.write(temp, Map.of("Manual.java", "overwritten")));
    }

    @Test
    void addingAndRemovingSdlHandleControlsFacadeGeneration() throws Exception {
        Path schema = temp.resolve("model.graphqls");
        Path profile = temp.resolve("java.json");
        Files.writeString(profile, """
                {"defaultPackage":"sample.model","lifecycleBase":"se.fk.data.modell.base.Livscykelhanterad",
                 "facadePackage":"sample.handles","types":{"Root":{
                   "javaType":"sample.model.Root","kind":"class","lifecycle":true}}}
                """);
        Files.writeString(schema, "directive @handle on OBJECT type Root @handle { id: ID! version: Int! }");
        Path output = temp.resolve("generated");
        new JavaGenerator(new SdlFrontend().read(List.of(schema)), JavaProfile.read(profile),
                JavaGenerator.defaultTemplates()).generate(output);
        assertTrue(Files.exists(output.resolve("sample/handles/RootHandle.java")));

        Files.writeString(schema, "directive @handle on OBJECT type Root { id: ID! version: Int! }");
        new JavaGenerator(new SdlFrontend().read(List.of(schema)), JavaProfile.read(profile),
                JavaGenerator.defaultTemplates()).generate(output);
        assertFalse(Files.exists(output.resolve("sample/handles/RootHandle.java")));
        assertTrue(Files.exists(output.resolve("sample/model/Root.java")));
    }

    @Test
    void facadeOverridesCannotTurnAnOrdinaryTypeIntoAHandle() throws Exception {
        Path profile = temp.resolve("java.json");
        String original = Files.readString(Path.of("../model/java.json"));
        Files.writeString(profile, original.replace("\"Yrkande\": \"Yrkanden\"", "\"Ersattning\": \"Ersattningar\""));
        var model = new SdlFrontend().read(List.of(Path.of("../model/rimfrost.graphqls")));
        assertThrows(IllegalArgumentException.class, () -> new JavaGenerator(model,
                JavaProfile.read(profile), JavaGenerator.defaultTemplates()));
    }
}
