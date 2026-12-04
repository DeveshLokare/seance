package dev.seance.core;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import net.jqwik.api.lifecycle.AddLifecycleHook;

/**
 * Number of tries of a jqwik property in the Default_Tier (1 to 100). In the Thorough_Tier the property
 * runs 100 tries. Use it instead of {@code @Property(tries = ...)}; combining both is an error.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@AddLifecycleHook(TieredTriesHook.class)
public @interface TieredTries {
    int value();
}
