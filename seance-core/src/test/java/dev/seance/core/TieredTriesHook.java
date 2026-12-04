package dev.seance.core;

import net.jqwik.api.JqwikException;
import net.jqwik.api.Property;
import net.jqwik.api.lifecycle.AroundPropertyHook;
import net.jqwik.api.lifecycle.PropertyExecutionResult;
import net.jqwik.api.lifecycle.PropertyExecutor;
import net.jqwik.api.lifecycle.PropertyLifecycleContext;

/** Sets the try count of a property annotated with {@link TieredTries} from the current {@link Tier}. */
public class TieredTriesHook implements AroundPropertyHook {

    @Override
    public PropertyExecutionResult aroundProperty(PropertyLifecycleContext context, PropertyExecutor property)
            throws Throwable {
        String name = context.targetMethod().getName();
        TieredTries annotation = context.findAnnotation(TieredTries.class).orElseThrow();
        int tries = annotation.value();
        if (tries < 1 || tries > Tier.THOROUGH_TRIES) {
            throw new JqwikException("@TieredTries on " + name + " must be between 1 and "
                    + Tier.THOROUGH_TRIES + " but was " + tries);
        }
        boolean explicit = context.findAnnotation(Property.class)
                .map(p -> p.tries() != Property.TRIES_NOT_SET).orElse(false);
        if (explicit) {
            throw new JqwikException("@TieredTries on " + name + " cannot be combined with @Property(tries = ...)");
        }
        context.attributes().setTries(Tier.current().tries(tries));
        return property.execute();
    }
}
