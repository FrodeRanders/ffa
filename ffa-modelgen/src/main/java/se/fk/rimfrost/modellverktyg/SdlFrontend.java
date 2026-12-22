package se.fk.rimfrost.modellverktyg;

import graphql.language.*;
import graphql.schema.idl.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;
import static se.fk.rimfrost.modellverktyg.SchemaModel.*;
import se.fk.rimfrost.modellverktyg.SchemaModel.Field;

/** SDL frontend: parser registry -> validated independent shapes, as in IPTO. */
public final class SdlFrontend {
    public SchemaModel read(List<Path> inputs) throws IOException {
        if (inputs.isEmpty()) throw new IllegalArgumentException("At least one SDL file is required");
        var registry = new TypeDefinitionRegistry();
        var contents = new ArrayList<String>();
        for (var input : inputs) {
            String text = Files.readString(input, StandardCharsets.UTF_8);
            contents.add(text);
            registry.merge(new SchemaParser().parse(text));
        }
        // Validate a model library without adding fake API operations to its shapes.
        var validation = new TypeDefinitionRegistry();
        for (String text : contents) validation.merge(new SchemaParser().parse(text));
        if (validation.schemaDefinition().isEmpty() && validation.getType("Query").isEmpty()) {
            String name = "ModelgenValidationQuery";
            while (validation.getType(name).isPresent()) name += "_";
            validation.merge(new SchemaParser().parse("type " + name + " { modelgen: String } schema { query: " + name + " }"));
        }
        new SchemaGenerator().makeExecutableSchema(validation,
                validationWiring());
        var operationTypes = new HashSet<>(List.of("Query", "Mutation", "Subscription"));
        registry.schemaDefinition().ifPresent(s -> s.getOperationTypeDefinitions().forEach(o -> operationTypes.add(o.getTypeName().getName())));
        registry.getSchemaExtensionDefinitions().forEach(s -> s.getOperationTypeDefinitions().forEach(o -> operationTypes.add(o.getTypeName().getName())));
        var types = new ArrayList<SchemaModel.Type>();
        for (var entry : new TreeMap<>(registry.types()).entrySet()) {
            var def = entry.getValue();
            if (operationTypes.contains(entry.getKey()) || entry.getKey().equals("ReferenceDataField")) continue;
            if (def instanceof ObjectTypeDefinition o) {
                var definitions = new ArrayList<ObjectTypeDefinition>(); definitions.add(o);
                definitions.addAll(registry.objectTypeExtensions().getOrDefault(o.getName(), List.of()));
                types.add(new SchemaModel.Type(o.getName(), Kind.OBJECT,
                    definitions.stream().flatMap(d -> d.getImplements().stream()).map(t -> ((TypeName)t).getName()).distinct().toList(), List.of(),
                    fields(definitions.stream().flatMap(d -> d.getFieldDefinitions().stream())), List.of(),
                    directives(definitions.stream().flatMap(d -> d.getDirectives().stream()))));
            } else if (def instanceof InterfaceTypeDefinition i) {
                var definitions = new ArrayList<InterfaceTypeDefinition>(); definitions.add(i);
                definitions.addAll(registry.interfaceTypeExtensions().getOrDefault(i.getName(), List.of()));
                types.add(new SchemaModel.Type(i.getName(), Kind.INTERFACE,
                    definitions.stream().flatMap(d -> d.getImplements().stream()).map(t -> ((TypeName)t).getName()).distinct().toList(), List.of(),
                    fields(definitions.stream().flatMap(d -> d.getFieldDefinitions().stream())), List.of(),
                    directives(definitions.stream().flatMap(d -> d.getDirectives().stream()))));
            } else if (def instanceof EnumTypeDefinition e) {
                var definitions = new ArrayList<EnumTypeDefinition>(); definitions.add(e);
                definitions.addAll(registry.enumTypeExtensions().getOrDefault(e.getName(), List.of()));
                types.add(new SchemaModel.Type(e.getName(), Kind.ENUM, List.of(), List.of(), List.of(),
                    definitions.stream().flatMap(d -> d.getEnumValueDefinitions().stream()).map(v -> new SchemaModel.EnumValue(v.getName(), directives(v.getDirectives().stream()))).toList(),
                    directives(definitions.stream().flatMap(d -> d.getDirectives().stream()))));
            } else if (def instanceof UnionTypeDefinition u) {
                var definitions = new ArrayList<UnionTypeDefinition>(); definitions.add(u);
                definitions.addAll(registry.unionTypeExtensions().getOrDefault(u.getName(), List.of()));
                types.add(new SchemaModel.Type(u.getName(), Kind.UNION, List.of(),
                    definitions.stream().flatMap(d -> d.getMemberTypes().stream()).map(t -> ((TypeName)t).getName()).distinct().toList(), List.of(), List.of(),
                    directives(definitions.stream().flatMap(d -> d.getDirectives().stream()))));
            } else if (def instanceof InputObjectTypeDefinition i) {
                var definitions = new ArrayList<InputObjectTypeDefinition>(); definitions.add(i);
                definitions.addAll(registry.inputObjectTypeExtensions().getOrDefault(i.getName(), List.of()));
                types.add(new SchemaModel.Type(i.getName(), Kind.INPUT, List.of(), List.of(),
                    definitions.stream().flatMap(d -> d.getInputValueDefinitions().stream()).map(f -> new Field(f.getName(), AstPrinter.printAstCompact(f.getType()), directives(f.getDirectives().stream()))).toList(), List.of(), List.of()));
            }
        }
        var model = new SchemaModel(List.copyOf(types), GeneratedFiles.hash(String.join("\n", contents)));
        validateMetadata(model);
        return model;
    }
    static RuntimeWiring validationWiring() {
        return RuntimeWiring.newRuntimeWiring().wiringFactory(new MockedWiringFactory()).build();
    }

    private static List<Field> fields(Stream<FieldDefinition> fields) {
        return fields.map(f -> new Field(f.getName(), AstPrinter.printAstCompact(f.getType()), directives(f.getDirectives().stream()))).toList();
    }
    private static List<SchemaModel.Directive> directives(Stream<graphql.language.Directive> values) {
        return values.map(d -> {
            var args = new LinkedHashMap<String,Object>();
            d.getArguments().forEach(a -> args.put(a.getName(), literal(a.getValue())));
            return new SchemaModel.Directive(d.getName(), Collections.unmodifiableMap(args));
        }).toList();
    }
    private static Object literal(Value<?> value) {
        if (value instanceof StringValue v) return v.getValue();
        if (value instanceof IntValue v) return v.getValue();
        if (value instanceof FloatValue v) return v.getValue();
        if (value instanceof BooleanValue v) return v.isValue();
        if (value instanceof graphql.language.EnumValue v) return v.getName();
        if (value instanceof NullValue) return null;
        if (value instanceof ArrayValue v) return v.getValues().stream().map(SdlFrontend::literal).toList();
        if (value instanceof ObjectValue v) {
            var map = new LinkedHashMap<String,Object>();
            v.getObjectFields().forEach(f -> map.put(f.getName(), literal(f.getValue())));
            return Collections.unmodifiableMap(map);
        }
        throw new IllegalArgumentException("Unsupported SDL constant " + value);
    }
    static void validateMetadata(SchemaModel model) {
        var index = model.index();
        for (var type : model.types()) {
            var descriptorTypes = new HashMap<String,String>();
            if (type.has("handle") && type.kind() != Kind.OBJECT) throw new IllegalArgumentException("Handle must be an object: " + type.name());
            for (var d : type.directives()) if (d.name().equals("referenceData")) {
                for (var raw : (List<?>) d.arguments().getOrDefault("fields", List.of())) {
                    var descriptor = (Map<?,?>)raw;
                    String descriptorName = (String)descriptor.get("name");
                    String descriptorType = (String)descriptor.get("type");
                    if (descriptorTypes.putIfAbsent(descriptorName, descriptorType) != null)
                        throw new IllegalArgumentException("Duplicate reference-data field " + type.name() + "." + descriptorName);
                    String target = descriptorType.replace("[", "").replace("]", "").replace("!", "");
                    if (!Set.of("String", "Int", "Float", "Boolean").contains(target) &&
                        (!index.containsKey(target) || index.get(target).kind() != Kind.ENUM))
                        throw new IllegalArgumentException("Unknown reference data type " + target);
                }
            }
            for (var value : type.values()) {
                var relationFields = new HashSet<String>();
                for (var d : value.directives()) if (d.name().equals("referenceRelation")) {
                String relationField = (String)d.arguments().get("field");
                String target = (String)d.arguments().get("type");
                String declared = descriptorTypes.get(relationField);
                if (declared == null || !declared.replace("[", "").replace("]", "").replace("!", "").equals(target))
                    throw new IllegalArgumentException("Reference relation field/type mismatch: " + type.name() + "." + value.name() + "." + relationField);
                if (!relationFields.add(relationField)) throw new IllegalArgumentException("Duplicate reference relation " + relationField);
                boolean many = Boolean.TRUE.equals(d.arguments().get("many"));
                if (many != declared.startsWith("[") || (!many && ((List<?>)d.arguments().get("values")).size() != 1))
                    throw new IllegalArgumentException("Reference relation cardinality mismatch: " + relationField);
                var destination = index.get(target);
                if (destination == null || destination.kind() != Kind.ENUM) throw new IllegalArgumentException("Unknown enum relation target " + target);
                for (var name : (List<?>)d.arguments().get("values"))
                    if (destination.values().stream().noneMatch(v -> v.name().equals(name)))
                        throw new IllegalArgumentException("Unknown enum relation value " + target + "." + name);
                }
            }
        }
    }
}
