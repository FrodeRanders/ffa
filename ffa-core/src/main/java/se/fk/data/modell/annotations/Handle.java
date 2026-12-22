package se.fk.data.modell.annotations;

import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/** En modellrot som får skickas och återläsas som ett eget dokument. */
@Inherited
@Retention(RUNTIME)
@Target(TYPE)
public @interface Handle {
}
