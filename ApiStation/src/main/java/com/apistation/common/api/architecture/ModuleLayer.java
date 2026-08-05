package com.apistation.common.api.architecture;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target(ElementType.PACKAGE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ModuleLayer {

    Type value();

    enum Type {
        API,
        INTERNAL,
        APPLICATION,
        DOMAIN,
        INFRASTRUCTURE,
        WEB
    }
}

