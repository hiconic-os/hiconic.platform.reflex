// Licensed under the Apache License, Version 2.0.
package hiconic.rx.platform.model.configuration.vd;
import com.braintribe.model.generic.annotation.meta.PositionalArguments;
import com.braintribe.model.generic.annotation.meta.Mandatory;
import com.braintribe.model.generic.reflection.EntityType;
import com.braintribe.model.generic.reflection.EntityTypes;
import com.braintribe.model.generic.value.type.StringDescriptor;

/** Canonical absolute OS path with slash separators. No directory creation or environment discovery. */
@PositionalArguments({"path", "base"})
public interface CanonicalPath extends StringDescriptor {
    EntityType<CanonicalPath> T = EntityTypes.T(CanonicalPath.class);
    @Mandatory String getPath();
    void setPath(String path);
    /** Optional base directory; defaults to reflex.app.dir, or the working directory if unset. */
    String getBase();
    void setBase(String base);
}
