package se.fk.rimfrost.modellverktyg;

import java.util.List;
import java.util.Map;

/** Language-neutral model boundary between frontends and target realization. */
public record SchemaModel(List<Type> types, String sourceHash) {
    public enum Kind { OBJECT, INTERFACE, ENUM, UNION, INPUT }
    public record Directive(String name, Map<String, Object> arguments) {}
    public record Field(String name, String type, List<Directive> directives) {}
    public record EnumValue(String name, List<Directive> directives) {}
    public record Type(String name, Kind kind, List<String> interfaces, List<String> members,
                       List<Field> fields, List<EnumValue> values, List<Directive> directives) {
        public boolean has(String name) { return directives.stream().anyMatch(d -> d.name().equals(name)); }
    }
    public Map<String,Type> index() {
        return types.stream().collect(java.util.stream.Collectors.toMap(Type::name, t -> t));
    }
}
