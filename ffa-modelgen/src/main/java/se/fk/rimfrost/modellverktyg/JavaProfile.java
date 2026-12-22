package se.fk.rimfrost.modellverktyg;

import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import javax.lang.model.SourceVersion;

public record JavaProfile(String defaultPackage, String lifecycleBase, String contextBase, String facadePackage,
                          Map<String,String> scalarMappings, Map<String,Binding> types,
                          Map<String,java.util.List<String>> annotations, Map<String,String> facades) {
    public record Binding(String javaType, String kind, String superclass, boolean lifecycle) {}
    public JavaProfile {
        requireName(defaultPackage, "defaultPackage");
        requireName(lifecycleBase, "lifecycleBase");
        requireName(facadePackage, "facadePackage");
        scalarMappings = scalarMappings == null ? Map.of() : Map.copyOf(scalarMappings);
        annotations = annotations == null ? Map.of() : Map.copyOf(annotations);
        types = types == null ? Map.of() : Map.copyOf(types);
        facades = facades == null ? Map.of() : Map.copyOf(facades);
        facades.values().forEach(name -> requireIdentifier(name, "facade"));
        scalarMappings.values().forEach(JavaProfile::requireScalarType);
        types.forEach((name,b) -> {
            requireName(b.javaType(), "Java type for " + name);
            if (!java.util.Set.of("class", "abstractClass", "interface", "enum", "alias").contains(b.kind()))
                throw new IllegalArgumentException("Unknown Java kind for " + name + ": " + b.kind());
        });
    }
    public static JavaProfile read(Path path) throws IOException {
        return JsonMapper.builder().build().readValue(path.toFile(), JavaProfile.class);
    }
    public Binding binding(SchemaModel.Type type) {
        return types.getOrDefault(type.name(), new Binding(defaultPackage + "." + type.name(),
                switch (type.kind()) { case INTERFACE, UNION -> "interface"; case ENUM -> "enum"; default -> "class"; }, null, false));
    }
    private static void requireScalarType(String value) {
        // Binary scalars use an array reference type, not a class name.
        if (!"byte[]".equals(value)) requireName(value, "scalar mapping");
    }
    public static void requireName(String value, String role) {
        if (value == null || !SourceVersion.isName(value, SourceVersion.RELEASE_21))
            throw new IllegalArgumentException("Invalid Java " + role + ": " + value);
    }
    public static void requireIdentifier(String value, String role) {
        if (!SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value, SourceVersion.RELEASE_21))
            throw new IllegalArgumentException("Invalid Java " + role + ": " + value);
    }
}
