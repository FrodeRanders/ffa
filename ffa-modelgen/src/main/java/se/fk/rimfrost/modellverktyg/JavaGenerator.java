package se.fk.rimfrost.modellverktyg;

import tools.jackson.databind.json.JsonMapper;
import org.stringtemplate.v4.*;
import org.stringtemplate.v4.misc.STMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import static se.fk.rimfrost.modellverktyg.SchemaModel.*;

/** Realizes independent model shapes using a Java profile and ST4 templates. */
public final class JavaGenerator {
    private final SchemaModel model;
    private final JavaProfile profile;
    private final Map<String,SchemaModel.Type> types;
    private final STGroupString templates;
    private final List<String> templateErrors = new ArrayList<>();
    private final Map<String,String> output = new TreeMap<>();

    public JavaGenerator(SchemaModel model, JavaProfile profile, String templateSource) {
        this.model = model; this.profile = profile; this.types = model.index();
        templates = new STGroupString("java.stg", templateSource, '$', '$');
        templates.setListener(new STErrorListener() {
            public void compileTimeError(STMessage e) { templateErrors.add(e.toString()); }
            public void runTimeError(STMessage e) { templateErrors.add(e.toString()); }
            public void IOError(STMessage e) { templateErrors.add(e.toString()); }
            public void internalError(STMessage e) { templateErrors.add(e.toString()); }
        });
        validateProfile();
    }
    public static String defaultTemplates() throws IOException {
        try (var input = JavaGenerator.class.getResourceAsStream("/templates/java.stg")) {
            if (input == null) throw new IOException("Missing ST4 resource templates/java.stg");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    public Map<String,String> render() throws IOException {
        output.clear();
        for (var type : model.types()) {
            var binding = profile.binding(type);
            if (binding.kind().equals("alias")) continue;
            if (type.kind() == Kind.ENUM) emit(binding.javaType(), renderEnum(type));
            else emit(binding.javaType(), renderClass(type));
            if (type.has("handle"))
                emit(profile.facadePackage() + "." + facadeName(type), template("facade",
                        "packageName", profile.facadePackage(), "name", facadeName(type), "rootType", binding.javaType()));
        }
        var manifest = new LinkedHashMap<String,Object>();
        manifest.put("formatVersion", 1); manifest.put("sourceHash", model.sourceHash());
        manifest.put("types", model.types());
        manifest.put("javaBindings", model.types().stream().map(t -> Map.of("sdlType", t.name(), "javaType", profile.binding(t).javaType(), "kind", profile.binding(t).kind(), "lifecycle", profile.binding(t).lifecycle())).toList());
        manifest.put("handles", model.types().stream().filter(t -> t.has("handle")).map(SchemaModel.Type::name).toList());
        manifest.put("facades", model.types().stream().filter(t -> t.has("handle"))
                .map(t -> Map.of("type", t.name(), "javaType", profile.facadePackage() + "." + facadeName(t))).toList());
        output.put("model-manifest.json", JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(manifest) + "\n");
        if (!templateErrors.isEmpty()) throw new IllegalArgumentException("ST4 errors: " + String.join("; ", templateErrors));
        return Collections.unmodifiableMap(new TreeMap<>(output));
    }
    public void generate(Path directory) throws IOException { GeneratedFiles.write(directory, render()); }
    private void emit(String javaName, String content) {
        String path = javaName.replace('.', '/') + ".java";
        if (output.putIfAbsent(path, content + "\n") != null) throw new IllegalArgumentException("Duplicate output type " + javaName);
    }
    private String template(String name, Object... attrs) {
        var st = templates.getInstanceOf(name);
        if (st == null) throw new IllegalArgumentException("Missing ST4 template " + name);
        for (int i=0; i<attrs.length; i+=2) st.add((String)attrs[i], attrs[i+1]);
        String text = st.render(Locale.ROOT);
        if (!templateErrors.isEmpty()) throw new IllegalArgumentException("ST4 errors: " + String.join("; ", templateErrors));
        return text;
    }
    private void validateProfile() {
        for (var name : profile.types().keySet()) if (!types.containsKey(name))
            throw new IllegalArgumentException("Profile refers to missing SDL type " + name);
        for (var name : profile.facades().keySet()) if (!types.containsKey(name) || !types.get(name).has("handle"))
            throw new IllegalArgumentException("Facade binding must refer to an SDL @handle: " + name);
        var owners = new HashSet<String>();
        for (var type : model.types()) {
            var b = profile.binding(type);
            if (!b.kind().equals("alias") && !owners.add(b.javaType().toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Duplicate Java type (case-insensitive) " + b.javaType());
            if (type.kind() == Kind.ENUM && !b.kind().equals("enum")) throw new IllegalArgumentException("Enum binding must be enum: " + type.name());
            if (type.has("handle") && !b.kind().equals("class")) throw new IllegalArgumentException("Handle must be a concrete class: " + type.name());
            if (type.has("handle") && !b.lifecycle()) throw new IllegalArgumentException("Handle must use the PoC lifecycle: " + type.name());
            if (type.has("handle") && !owners.add((profile.facadePackage() + "." + facadeName(type)).toLowerCase(Locale.ROOT)))
                throw new IllegalArgumentException("Duplicate facade type " + facadeName(type));
            Set<String> seen = new HashSet<>();
            var cursor = type;
            while (superType(cursor) != null) {
                if (!seen.add(cursor.name())) throw new IllegalArgumentException("Cyclic Java inheritance at " + cursor.name());
                cursor = superType(cursor);
            }
            for (var field : type.fields()) JavaProfile.requireIdentifier(field.name(), "field");
            for (var value : type.values()) JavaProfile.requireIdentifier(value.name(), "enum constant");
            if (b.lifecycle()) {
                var id = field(type, "id"); var version = field(type, "version");
                if (!id.type().endsWith("!") || !version.type().equals("Int!"))
                    throw new IllegalArgumentException("Lifecycle requires non-null id and Int! version: " + type.name());
                var parent = superType(type);
                if (parent != null && !profile.binding(parent).lifecycle()) throw new IllegalArgumentException("Lifecycle cannot be introduced below unmanaged superclass: " + type.name());
                if (parent != null && !field(parent,"id").type().equals(id.type())) throw new IllegalArgumentException("Incompatible inherited lifecycle identity: " + type.name());
            }
            for (var parent : type.interfaces()) {
                var pb = profile.binding(types.get(parent));
                if (Set.of("class","abstractClass").contains(pb.kind()) && !isAncestor(type,parent))
                    throw new IllegalArgumentException("SDL contract " + parent + " needs a compatible Java superclass for " + type.name());
            }
        }
    }
    private boolean isAncestor(SchemaModel.Type type, String ancestor) {
        var current = superType(type);
        while (current != null) {
            if (current.name().equals(ancestor)) return true;
            current = superType(current);
        }
        return false;
    }
    private SchemaModel.Type superType(SchemaModel.Type type) {
        String name = profile.binding(type).superclass();
        if (name == null) return null;
        var parent = types.get(name);
        if (parent == null || !Set.of("class","abstractClass").contains(profile.binding(parent).kind()))
            throw new IllegalArgumentException("Invalid Java superclass " + name + " for " + type.name());
        if (!type.interfaces().contains(name) && type.interfaces().stream().noneMatch(n ->
                profile.binding(types.get(n)).kind().equals("alias") && profile.binding(types.get(n)).javaType().equals(profile.binding(parent).javaType())))
            throw new IllegalArgumentException("Superclass does not implement compatible SDL contracts: " + name);
        return parent;
    }
    private Field field(SchemaModel.Type type, String name) {
        return type.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow(() -> new IllegalArgumentException("Missing " + type.name()+"."+name));
    }
    private String renderClass(SchemaModel.Type type) {
        var b = profile.binding(type);
        boolean iface = b.kind().equals("interface");
        var parent = superType(type);
        var contracts = new LinkedHashSet<String>();
        for (String name : type.interfaces()) if (profile.binding(types.get(name)).kind().equals("interface")) contracts.add(profile.binding(types.get(name)).javaType());
        for (var union : model.types()) if (union.kind() == Kind.UNION && union.members().contains(type.name())) {
            if (!profile.binding(union).kind().equals("interface")) throw new IllegalArgumentException("Union needs a Java interface: " + union.name());
            contracts.add(profile.binding(union).javaType());
        }
        String declaration = "public " + (iface ? "interface " : b.kind().equals("abstractClass") ? "abstract class " : "class ") + simple(b.javaType());
        if (iface && !contracts.isEmpty()) declaration += " extends " + String.join(", ", contracts);
        if (!iface) {
            if (parent != null) declaration += " extends " + profile.binding(parent).javaType();
            else if (b.lifecycle()) declaration += " extends " + profile.lifecycleBase();
            if (!contracts.isEmpty()) declaration += " implements " + String.join(", ", contracts);
        }
        var inherited = parent == null ? Map.<String,Field>of() : parent.fields().stream().collect(Collectors.toMap(Field::name, f -> f));
        var declarations = new ArrayList<String>(); var accessors = new ArrayList<String>();
        for (var f : type.fields()) {
            if (!iface && inherited.containsKey(f.name())) {
                if (!inherited.get(f.name()).type().equals(f.type())) throw new IllegalArgumentException("Unsupported covariant property " + type.name()+"."+f.name());
                continue;
            }
            if (!iface && b.lifecycle() && Set.of("id","version").contains(f.name())) continue;
            String java = javaType(f.type(), false);
            if (!iface) declarations.add(template("field", "type", java, "name", f.name(),
                    "annotations", profile.annotations().getOrDefault(type.name()+"."+f.name(), List.of()),
                    "initializer", f.type().startsWith("[") ? " = new java.util.ArrayList<>()" : ""));
            accessors.add(template(iface ? "interfaceAccessors" : "accessors", "type", java, "name", f.name(), "cap", capitalize(f.name()),
                    "value", f.name()));
        }
        return template("classFile", "packageName", pkg(b.javaType()), "declaration", declaration, "annotations", classAnnotations(type), "fields", declarations, "methods", accessors);
    }

    private List<String> classAnnotations(SchemaModel.Type type) {
        var result = new ArrayList<String>();
        result.add("@com.fasterxml.jackson.annotation.JsonAutoDetect(fieldVisibility = com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.ANY, getterVisibility = com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE, isGetterVisibility = com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE, setterVisibility = com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE)");
        if (profile.contextBase() != null)
            result.add("@se.fk.data.modell.annotations.Context(" + javaLiteral(profile.contextBase() + type.name() + "/1.0") + ")");
        var kind = profile.binding(type).kind();
        if (type.has("handle")) result.add("@se.fk.data.modell.annotations.Handle");
        if (type.has("handle") || Set.of("abstractClass", "interface").contains(kind)) {
            var subtypes = new ArrayList<>(model.types().stream()
                    .filter(t -> profile.binding(t).kind().equals("class"))
                    .filter(t -> isAncestor(t, type.name()) || t.interfaces().contains(type.name()) || type.members().contains(t.name()))
                    .map(t -> "@com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = " + profile.binding(t).javaType()
                            + ".class, name = " + javaLiteral(profile.binding(t).javaType()) + ")").toList());
            if (type.has("handle")) subtypes.addFirst("@com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = "
                    + profile.binding(type).javaType() + ".class, name = " + javaLiteral(profile.binding(type).javaType()) + ")");
            result.add("@com.fasterxml.jackson.annotation.JsonTypeInfo(use = com.fasterxml.jackson.annotation.JsonTypeInfo.Id.NAME, include = com.fasterxml.jackson.annotation.JsonTypeInfo.As.EXISTING_PROPERTY, property = \"@type\")");
            result.add("@com.fasterxml.jackson.annotation.JsonSubTypes({" + String.join(", ", subtypes) + "})");
        }
        result.addAll(profile.annotations().getOrDefault(type.name(), List.of()));
        return result;
    }

    private String facadeName(SchemaModel.Type type) {
        return profile.facades().getOrDefault(type.name(), type.name() + "Handle");
    }
    private String renderEnum(SchemaModel.Type type) {
        var b = profile.binding(type);
        List<?> descriptors = type.directives().stream().filter(d -> d.name().equals("referenceData")).map(d -> (List<?>)d.arguments().getOrDefault("fields",List.of())).findFirst().orElse(List.of());
        var fields = new ArrayList<String>(); var params = new ArrayList<String>(); var assignments = new ArrayList<String>(); var getters = new ArrayList<String>();
        for (var raw : descriptors) {
            var d = (Map<?,?>)raw; String name=(String)d.get("name"), java=javaType((String)d.get("type"),false);
            JavaProfile.requireIdentifier(name,"enum property");
            fields.add(template("enumField","type",java,"name",name)); params.add(java+" "+name);
            assignments.add("this."+name+" = "+name+";"); getters.add(template("getter","type",java,"name",name,"cap",capitalize(name)));
        }
        var values = new ArrayList<String>();
        for (var value : type.values()) {
            var metadata = new HashMap<String,Object>(); var relations=new HashMap<String,SchemaModel.Directive>();
            for (var d : value.directives()) {
                if (d.name().equals("referenceValue")) metadata.putAll(d.arguments());
                if (d.name().equals("referenceRelation")) relations.put((String)d.arguments().get("field"),d);
            }
            var arguments = new ArrayList<String>();
            for (var raw : descriptors) {
                var d=(Map<?,?>)raw;String name=(String)d.get("name");
                if (relations.containsKey(name)) {
                    var rel=relations.get(name).arguments();
                    String target=profile.binding(types.get((String)rel.get("type"))).javaType();
                    var names=((List<?>)rel.get("values")).stream().map(v -> target+"."+v).toList();
                    boolean many=Boolean.TRUE.equals(rel.get("many"));
                    if (!many && names.size()!=1) throw new IllegalArgumentException("Scalar reference needs one value: "+type.name()+"."+value.name()+"."+name);
                    arguments.add(many?"java.util.List.of("+String.join(", ",names)+")":names.getFirst());
                } else if (metadata.containsKey(name)) arguments.add(javaLiteral(metadata.get(name)));
                else throw new IllegalArgumentException("Missing enum metadata "+type.name()+"."+value.name()+"."+name);
            }
            values.add(value.name()+(descriptors.isEmpty()?"":"("+String.join(", ",arguments)+")"));
        }
        String constructor=descriptors.isEmpty()?null:template("enumConstructor","name",simple(b.javaType()),"params",params,"assignments",assignments);
        String fromKod=descriptors.stream().anyMatch(d -> ((Map<?,?>)d).get("name").equals("kod"))?template("fromKod","name",simple(b.javaType())):null;
        return template("enumFile","packageName",pkg(b.javaType()),"name",simple(b.javaType()),"values",values,"fields",fields,"constructor",constructor,"getters",getters,"fromKod",fromKod);
    }
    private String javaType(String graphqlType, boolean boxed) {
        boolean required=graphqlType.endsWith("!");
        String type=required?graphqlType.substring(0,graphqlType.length()-1):graphqlType;
        if (type.startsWith("[")) return "java.util.List<"+javaType(type.substring(1,type.length()-1),true)+">";
        if (required && !boxed) {
            switch(type) { case "Int": return "int"; case "Float": return "double"; case "Boolean": return "boolean"; case "Long": return "long"; }
        }
        return switch(type) {
            case "String","ID" -> "java.lang.String";
            case "Int" -> "java.lang.Integer";
            case "Float" -> "java.lang.Double";
            case "Boolean" -> "java.lang.Boolean";
            default -> {
                if (profile.scalarMappings().containsKey(type)) yield profile.scalarMappings().get(type);
                if (!types.containsKey(type)) throw new IllegalArgumentException("No Java mapping for scalar/type " + type);
                yield profile.binding(types.get(type)).javaType();
            }
        };
    }
    private static String javaLiteral(Object value) {
        if (value==null)return "null";
        if(value instanceof String s)return JsonMapper.builder().build().writeValueAsString(s);
        return value.toString();
    }
    private static String capitalize(String value) { return Character.toUpperCase(value.charAt(0))+value.substring(1); }
    private static String pkg(String value) { return value.substring(0,value.lastIndexOf('.')); }
    private static String simple(String value) { return value.substring(value.lastIndexOf('.')+1); }
}
