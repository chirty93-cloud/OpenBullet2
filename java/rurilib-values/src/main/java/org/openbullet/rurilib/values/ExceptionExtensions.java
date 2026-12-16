package org.openbullet.rurilib.values;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.StringJoiner;

/** Formats exception messages from the outer exception down to its root cause. */
public final class ExceptionExtensions {
    private ExceptionExtensions() {}

    /** Includes each distinct cause once, without stack frames or suppressed exceptions. */
    public static String prettyPrint(Throwable error) {
        var messages = new StringJoiner(" | ");
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (var cause = error; cause != null && seen.add(cause); cause = cause.getCause()) {
            messages.add(cause.getClass().getName() + ": " + Objects.toString(cause.getMessage(), ""));
        }
        return messages.toString();
    }
}
