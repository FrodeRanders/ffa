package se.fk.data.modell.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import se.fk.data.modell.utils.DigestUtils;
import se.fk.data.modell.base.Livscykelhanterad;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ValueDeserializer;

/**
 * Sparar det återlästa objektets kontrollsumma som referens för nästa lagring.
 */
public final class LifecycleAwareDeserializer<T extends Livscykelhanterad> extends tools.jackson.databind.deser.std.DelegatingDeserializer {
    private static final Logger log = LoggerFactory.getLogger(LifecycleAwareDeserializer.class);

    private final Class<T> type;
    private final ObjectMapper canonicalMapper;

    public LifecycleAwareDeserializer(
            ValueDeserializer<?> delegate,
            Class<T> type,
            ObjectMapper canonicalMapper
    ) {
        super(delegate);
        this.type = type;
        this.canonicalMapper = canonicalMapper;

        log.debug("Created for {}", type.getCanonicalName());
    }

    @Override

    protected ValueDeserializer<?> newDelegatingInstance(ValueDeserializer<?> newDelegate) {
        return new LifecycleAwareDeserializer<>(newDelegate, type, canonicalMapper);
    }

    @Override
    public Object deserialize(
            JsonParser p,
            DeserializationContext ctxt
    ) throws JacksonException {

        //noinspection unchecked
        T bean = (T) super.deserialize(p, ctxt);
        log.debug("Deserialized bean {}@{}", bean.getClass().getCanonicalName(), String.format("%08x", bean.hashCode()));

        // Baslinjen beskriver objektet efter bindning, så en oförändrad återlagring behåller versionen.
        byte[] pristine = DigestUtils.computeDigest(bean, canonicalMapper);
        ((LifecycleState) bean).resetDigest(pristine);
        return bean;
    }
}
