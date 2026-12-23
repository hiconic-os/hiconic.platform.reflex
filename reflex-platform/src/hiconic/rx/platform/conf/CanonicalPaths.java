// Licensed under the Apache License, Version 2.0.
package hiconic.rx.platform.conf;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.io.File;
import com.braintribe.gm.model.reason.Maybe;
import com.braintribe.gm.model.reason.Reasons;
import com.braintribe.gm.model.reason.config.ConfigurationError;

/** Filesystem-only path handling. Does not know repositories, JDBC or development environments. */
public final class CanonicalPaths {
    private CanonicalPaths() {}
    public static Maybe<String> resolve(String path, String base) {
        try {
            if (path == null) return error("Path is required");
            // Config accepts either separator spelling, but cannot translate a foreign drive/share.
            String normalized = path.replace('\\', '/');
            String normalizedBase = (base == null ? "." : base).replace('\\', '/');
            if (File.separatorChar != '\\' && (windowsAbsolute(normalized) || windowsAbsolute(normalizedBase)))
                return error("A Windows drive/UNC path cannot be resolved on this operating system");
            Path target = Path.of(normalized);
            if (!target.isAbsolute()) target = Path.of(normalizedBase).resolve(target);
            return Maybe.complete(target.toFile().getCanonicalPath().replace('\\', '/'));
        } catch (InvalidPathException | IOException | SecurityException e) {
            return error("Cannot canonicalize filesystem path: " + e.getMessage());
        }
    }
    private static boolean windowsAbsolute(String value) { return value.matches("^[A-Za-z]:.*") || value.startsWith("//"); }
    private static Maybe<String> error(String text) { return Reasons.build(ConfigurationError.T).text(text).toMaybe(); }
}
