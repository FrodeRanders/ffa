package se.fk.data.modell.v1;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Gemensam bas för handläggningens resultat, med centralt förvaltad identitet och version.
 */
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "@type"
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = Ersattning.class, name = "se.fk.data.modell.v1.Ersattning"),
        @JsonSubTypes.Type(value = Intyg.class, name = "se.fk.data.modell.v1.Intyg"),
        @JsonSubTypes.Type(value = Krav.class, name = "se.fk.data.modell.v1.Krav"),
        @JsonSubTypes.Type(value = RattenTillPeriod.class, name = "se.fk.data.modell.v1.RattenTillPeriod"),
        @JsonSubTypes.Type(value = BedomdArbetsformaga.class, name = "se.fk.data.modell.v1.BedomdArbetsformaga")
})
public abstract class ProduceratResultat extends Livscykelhanterad {

    public ProduceratResultat() {
    } // Behövs vid återläsning med Jackson.

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("ProduceratResultat{");
        sb.append(super.toString());
        sb.append('}');
        return sb.toString();
    }
}
