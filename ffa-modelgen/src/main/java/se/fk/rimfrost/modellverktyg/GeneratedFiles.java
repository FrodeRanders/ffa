package se.fk.rimfrost.modellverktyg;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Own only enumerated generated files; preserve hand-written and edited files. */
public final class GeneratedFiles {
    private static final String MANIFEST = ".rimfrost-modelgen.json";
    private static final ObjectMapper JSON = JsonMapper.builder().build();
    public record Manifest(int formatVersion, Map<String,String> files) {}
    public static String hash(String content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static void write(Path directory, Map<String,String> content) throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(root)) throw new IOException("Output directory is a symbolic link: " + root);
        Path manifest = root.resolve(MANIFEST);
        Manifest previous = Files.exists(manifest) ? JSON.readValue(manifest.toFile(), Manifest.class) : new Manifest(1, Map.of());
        if (previous.formatVersion() != 1) throw new IOException("Unknown generator manifest version");
        var all = new TreeSet<>(content.keySet()); all.addAll(previous.files().keySet());
        // Preflight everything before any mutation.
        for (String relative : all) {
            Path target = resolve(root, relative);
            for (Path cursor = target; cursor != null && cursor.startsWith(root); cursor = cursor.getParent())
                if (Files.isSymbolicLink(cursor)) throw new IOException("Symbolic link in generated output: " + cursor);
            if (Files.exists(target)) {
                String expected = previous.files().get(relative);
                if (expected == null || !expected.equals(hash(Files.readString(target))))
                    throw new IOException("Refusing to overwrite/remove unowned or edited file: " + target);
            }
        }
        Files.createDirectories(root);
        for (var entry : new TreeMap<>(content).entrySet()) {
            Path target = resolve(root, entry.getKey());
            Files.createDirectories(target.getParent());
            atomicWrite(target, entry.getValue());
        }
        for (String old : previous.files().keySet()) if (!content.containsKey(old)) Files.deleteIfExists(resolve(root, old));
        var hashes = new TreeMap<String,String>(); content.forEach((name, text) -> hashes.put(name, hash(text)));
        atomicWrite(manifest, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(new Manifest(1, hashes)) + "\n");
    }
    private static Path resolve(Path root, String relative) throws IOException {
        Path result = root.resolve(relative).normalize();
        if (relative.isBlank() || Path.of(relative).isAbsolute() || !result.startsWith(root) || result.equals(root) || result.equals(root.resolve(MANIFEST)))
            throw new IOException("Unsafe generated path: " + relative);
        return result;
    }
    private static void atomicWrite(Path target, String content) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), ".modelgen-", ".tmp");
        try {
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
