package com.hpms.service.storage;

import com.hpms.config.StorageProperties;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The shape of every object key this node writes, {@code <prefix>/<area>/<ownerId>/<uuid>.<ext>}, and the check that
 * a key received from a client has exactly that shape.
 *
 * <p>The bucket and credentials may be shared by several environments (development next to production), so the
 * configured prefix is the only thing keeping a developer's machine away from real files. A client therefore never
 * names a location: it can only send back a key this node handed out, and anything else, including a key of another
 * prefix, another owner or one that climbs with {@code ..}, is refused before it reaches the store.
 */
@Component
public class ObjectKeyPolicy {

    private static final Pattern PREFIX_SHAPE = Pattern.compile("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*");
    private static final String FILE_NAME_SHAPE =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.[a-z0-9]{1,5}";

    private final String prefix;

    public ObjectKeyPolicy(StorageProperties properties) {
        this.prefix = normalise(properties.keyPrefix());
    }

    /** A new, never reused key for a file of {@code ownerId}; {@code extension} is lower case and without the dot. */
    public String newKey(String area, String ownerId, String extension) {
        return folder(area, ownerId) + UUID.randomUUID() + "." + extension;
    }

    /** Whether {@code key} is a key this node issues for {@code ownerId} in {@code area}. */
    public boolean owns(String key, String area, String ownerId) {
        return key != null
                && Pattern.matches(Pattern.quote(folder(area, ownerId)) + FILE_NAME_SHAPE, key);
    }

    private String folder(String area, String ownerId) {
        return prefix + "/" + area + "/" + ownerId + "/";
    }

    private static String normalise(String configured) {
        String value = configured == null ? "" : configured.strip();
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.isEmpty()) {
            throw new IllegalStateException(
                    "HPMS_S3_PREFIX is required: it separates this environment's files in a shared bucket "
                            + "(for example dev on a developer machine, prod in production)");
        }
        boolean climbs = false;
        for (String segment : value.split("/")) {
            climbs |= segment.equals(".") || segment.equals("..");
        }
        if (climbs || !PREFIX_SHAPE.matcher(value).matches()) {
            throw new IllegalStateException(
                    "HPMS_S3_PREFIX may only contain letters, digits, '.', '_', '-' and '/' between names");
        }
        return value;
    }
}
