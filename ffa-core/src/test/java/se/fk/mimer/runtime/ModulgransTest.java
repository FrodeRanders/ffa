package se.fk.mimer.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kontrollera gränsen med javac, även om testköraren själv använder klassökvägen.
 */
class ModulgransTest {
    @TempDir
    Path temp;

    private Result compile(String body) throws Exception {
        Path directory = Files.createTempDirectory(temp, "probe");
        Path descriptor = directory.resolve("module-info.java");
        Path source = directory.resolve("Probe.java");

        // Kompilera som en separat konsumentmodul, inte som en del av kärnans testkod.
        Files.writeString(descriptor, "module probe { requires se.fk.ffa.core; }");
        Files.writeString(source, "package probe; public class Probe { " + body + " }");

        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "javac").toString(),
                "-J-Duser.language=en", "--module-path", System.getProperty("java.class.path"),
                "-d", directory.resolve("out").toString(), descriptor.toString(), source.toString())
                .redirectErrorStream(true).start();

        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        return new Result(process.waitFor(), output);
    }

    @Test
    void formanFarAnvandaObjektOchLagringsApi() throws Exception {
        var result = compile("void run(se.fk.mimer.handles.Yrkanden<se.fk.data.modell.v2.Yrkande> repo) { "
                + "var y = new se.fk.data.modell.v2.Yrkande(); repo.lagra(y); y.getId(); y.getVersion(); }");
        assertEquals(0, result.exit(), result.output());
    }

    @Test
    void genereradModellArExporteradUtanAttExponeraLivscykelmutation() throws Exception {
        var result = compile("void run() { var y = new se.fk.data.modell.v2.Yrkande(); "
                + "y.getId(); y.getVersion(); y.getAvserSakfragaStallningstagande().add(new se.fk.data.modell.v2.Ersattning()); "
                + "new se.fk.data.modell.v2.Handlaggning().setYrkande(y); }");
        assertEquals(0, result.exit(), result.output());
        var mutation = compile("void run(se.fk.data.modell.v2.Yrkande y) { y.setVersion(99); }");
        assertNotEquals(0, mutation.exit());
    }

    @Test
    void modellklassernaDelarEnOffentligModelloberoendeBas() throws Exception {
        var result = compile("void run(se.fk.data.modell.base.Livscykelhanterad value) { value.getId(); value.getVersion(); } "
                + "void check() { run(new se.fk.data.modell.v2.Yrkande()); run(new se.fk.data.modell.v2.Handlaggning()); }");
        assertEquals(0, result.exit(), result.output());
    }

    @Test
    void genereradeFasaderAccepterarBaraRattRotOchBevararLokalaTyper() throws Exception {
        var valid = compile("static class Local extends se.fk.data.modell.v2.Yrkande { public String local; } "
                + "void run(se.fk.mimer.handles.Yrkanden<Local> repo, Local value) { "
                + "Local saved = repo.lagra(value); Local loaded = repo.lasProcess(\"process\"); } "
                + "se.fk.mimer.handles.Handlaggningar<se.fk.data.modell.v2.Handlaggning> cases;");
        assertEquals(0, valid.exit(), valid.output());
        for (String type : new String[]{"se.fk.data.modell.v2.Handlaggning", "se.fk.data.modell.v2.Ersattning"}) {
            var invalid = compile("se.fk.mimer.handles.Yrkanden<" + type + "> repo;");
            assertNotEquals(0, invalid.exit());
        }
    }

    @Test
    void internDatahanteringArInteExporterad() throws Exception {
        for (String type : new String[]{"se.fk.mimer.runtime.ModellCodec", "se.fk.mimer.runtime.ForvaltadeObjekt", "se.fk.mimer.runtime.Dokumentlager",
                "se.fk.data.modell.internal.LifecycleState", "se.fk.mimer.migration.MigrationEngine"}) {
            var result = compile(type + " value;");
            assertNotEquals(0, result.exit());
            assertTrue(result.output().contains("does not export"), result.output());
        }
    }

    @Test
    void jsonbibliotekOchMetadataKanInteAnvandasDirekt() throws Exception {
        var json = compile("tools.jackson.databind.ObjectMapper mapper;");
        assertNotEquals(0, json.exit());
        assertTrue(json.output().contains("does not read"), json.output());
        var jsonPath = compile("com.jayway.jsonpath.JsonPath path;");
        assertNotEquals(0, jsonPath.exit());
        assertTrue(jsonPath.output().contains("does not read"), jsonPath.output());
        var metadata = compile("void run(se.fk.data.modell.v2.Yrkande y) { y.version = 99; y.stepVersion(); }");
        assertNotEquals(0, metadata.exit());
    }

    private record Result(int exit, String output) {
    }
}
