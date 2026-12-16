package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExceptionExtensionsTest {
    @Test
    void includesAllCausesFromOuterToInner() {
        var error = new IllegalStateException("outer",
                new IllegalArgumentException("middle", new Exception("inner")));

        assertEquals("java.lang.IllegalStateException: outer | java.lang.IllegalArgumentException: middle"
                + " | java.lang.Exception: inner", ExceptionExtensions.prettyPrint(error));
    }

    @Test
    void returnsEmptyTextForNoException() {
        assertEquals("", ExceptionExtensions.prettyPrint(null));
    }

    @Test
    void leavesMissingMessageEmptyAndOmitsSuppressedExceptions() {
        var error = new Exception();
        error.addSuppressed(new Exception("suppressed"));

        assertEquals("java.lang.Exception: ", ExceptionExtensions.prettyPrint(error));
    }

    @Test
    void visitsEachExceptionOnceEvenIfTheirMessagesMatchAndCausesFormACycle() {
        var first = new Exception("same");
        var second = new Exception("same", first);
        first.initCause(second);

        assertEquals("java.lang.Exception: same | java.lang.Exception: same", ExceptionExtensions.prettyPrint(first));
    }
}
