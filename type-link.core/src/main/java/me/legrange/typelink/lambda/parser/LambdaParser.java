package me.legrange.typelink.lambda.parser;

import me.legrange.typelink.lambda.DecoderException;
import me.legrange.typelink.lambda.structure.Lambda;
import me.legrange.typelink.lambda.structure.MethodReference;
import me.legrange.typelink.lambda.structure.Value;

import java.io.Serializable;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.invoke.SerializedLambda;

import static me.legrange.typelink.lambda.parser.ClassUtil.findCodeModel;
import static me.legrange.typelink.lambda.parser.ClassUtil.getCapturedArguments;
import static me.legrange.typelink.lambda.parser.ClassUtil.methodReferenceTarget;
import static me.legrange.typelink.lambda.parser.ClassUtil.toSerializedLambda;

public final class LambdaParser {

    /**
     * When a lambda will not decode, its bytecode is logged here at {@code DEBUG}. It used to be printed to standard
     * output on every failure, which filled the logs of applications and of the test suite (whose tests of refused
     * constructs fail on purpose); the exception says what went wrong, and the bytecode is there for whoever turns
     * this logger up.
     */
    private static final Logger LOG = System.getLogger(LambdaParser.class.getName());

    private LambdaParser() {
    }

    /**
     * A lambda decodes to what its body does. A method reference, such as {@code Reminder::getDue}, has no body of its
     * own to read: it decodes to a {@link MethodReference} that carries the method and, when asked, the method's body.
     * Whether the method is a column or code to expand is for whoever knows the mapping to say.
     */
    public static Lambda parse(Serializable function) {
        // read once: it is what the lambda says about itself, and nothing about it is kept afterwards
        var serialized = toSerializedLambda(function);
        var args = getCapturedArguments(serialized);
        var target = methodReferenceTarget(serialized);
        if (target.isPresent()) {
            return new Lambda(new MethodReference(target.get(), new Memoized(() -> body(serialized, args.size()))), args);
        }
        return new Lambda(body(serialized, args.size()), args);
    }

    private static Value body(SerializedLambda function, int capturedCount) {
        var model = findCodeModel(function);
        try {
            return BytecodeParser.resolve(BytecodeParser.parseBytecode(model, capturedCount));
        } catch (DecoderException e) {
            if (LOG.isLoggable(Level.DEBUG)) {
                LOG.log(Level.DEBUG, "Bytecode of the lambda that failed to decode ({0}):{1}{2}",
                        e.getMessage(), System.lineSeparator(), BytecodePrinter.toText(model));
            }
            throw e;
        }
    }

}
