package se.fk.data.modell.v1;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Referens till en fysisk eller juridisk person som hör till ett yrkande.
 * Personreferensen har ingen egen livscykelversion här; ändringar ingår i ägarobjektets tillstånd.
 */
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "@type"
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = FysiskPerson.class, name = "se.fk.data.modell.v1.FysiskPerson"),
        @JsonSubTypes.Type(value = JuridiskPerson.class, name = "se.fk.data.modell.v1.JuridiskPerson")
})
public abstract class Person {
}
