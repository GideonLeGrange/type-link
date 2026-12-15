package me.legrange.typelink.lambda.lookup;


import me.legrange.typelink.lambda.DecoderException;
import me.legrange.typelink.lambda.structure.*;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.Optional.ofNullable;

@SuppressWarnings("SwitchStatementWithTooFewBranches")
public final class Virtual {

    private static final Method MAP_KEY_SET = mapMethod("keySet");
    private static final Method MAP_VALUES = mapMethod("values");

    public static Optional<VirtualMethod> lookupVirtual(Method method) throws DecoderException {
        return lookupVirtual(method.getDeclaringClass(), method.getName(), method.getParameterCount());
    }

    private static Optional<VirtualMethod> lookupVirtual(Class<?> targetClass, String methodName, int paramCount) throws DecoderException {
        if (Collection.class.isAssignableFrom(targetClass)) {
            return collection(methodName, paramCount);
        }
        if (Map.class.isAssignableFrom(targetClass)) {
            return map(methodName, paramCount);
        }
        if (Number.class.isAssignableFrom(targetClass)) {
            return number(methodName, paramCount);
        }
        if (String.class.isAssignableFrom(targetClass)) {
            return string(methodName, paramCount);
        }
        if (LocalDate.class.isAssignableFrom(targetClass)) {
            return localDate(methodName, paramCount);
        }
        if (LocalDateTime.class.isAssignableFrom(targetClass)) {
            return localDate(methodName, paramCount);
        }
        if (LocalTime.class.isAssignableFrom(targetClass)) {
            return localDate(methodName, paramCount);
        }
        // Instant has the same isAfter/isBefore/equals shape as the java.time types above, not Date's before/after,
        // and its epoch count, which makes a time usable in arithmetic: grouping by a time bucket, say.
        if (Instant.class.isAssignableFrom(targetClass)) {
            return instant(methodName, paramCount);
        }
        if (Date.class.isAssignableFrom(targetClass)) {
            return date(methodName, paramCount);
        }
        if (Optional.class.isAssignableFrom(targetClass)) {
            return optional(methodName, paramCount);
        }
        return object(methodName, paramCount);
    }

    private static Optional<VirtualMethod> string(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "startsWith" -> paramCount == 1
                    ? new VirtualMethod(list -> new StartsWith(list.getFirst(), list.getLast()))
                    : null;
            case "endsWith" -> paramCount == 1
                    ? new VirtualMethod(list -> new EndsWith(list.getFirst(), list.getLast()))
                    : null;
            case "equals" -> paramCount == 1
                    ? new VirtualMethod(list -> new Eq(list.getFirst(), list.getLast()))
                    : null;
            case "contains" -> paramCount == 1
                    ? new VirtualMethod(list -> new Contains(list.getFirst(), list.getLast()))
                    : null;
            default -> null;
        });
    }

    private static Optional<VirtualMethod> localDate(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "isAfter" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new IsAfter(list.getFirst(), list.getLast()));
                default -> null;
            };
            case "isBefore" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new IsBefore(list.getFirst(), list.getLast()));
                default -> null;
            };
            case "equals" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new Eq(list.getFirst(), list.getLast()));
                default -> null;
            };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> instant(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "getEpochSecond" -> paramCount == 0
                    ? new VirtualMethod(list -> new EpochTime(list.getFirst(), EpochTime.Unit.SECONDS))
                    : null;
            case "toEpochMilli" -> paramCount == 0
                    ? new VirtualMethod(list -> new EpochTime(list.getFirst(), EpochTime.Unit.MILLISECONDS))
                    : null;
            default -> localDate(methodName, paramCount).orElse(null);
        });
    }

    private static Optional<VirtualMethod> date(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "equals" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new Eq(list.getFirst(), list.getLast()));
                default -> null;
            };
            case "before" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new IsBefore(list.getFirst(), list.getLast()));
                default -> null;
            };
            case "after" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new IsAfter(list.getFirst(), list.getLast()));
                default -> null;
            };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> collection(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "contains" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new InSet(list.getLast(), list.getFirst()));
                default -> null;
            };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> object(String methodName, int paramCount) {
        return ofNullable(switch (methodName) {
            case "equals" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list ->
                        new Eq(list.getFirst(), list.getLast()));
                default -> null;
            };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> number(String methodName, int paramCount) {
        return ofNullable(switch (methodName) {
            case "equals" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new Eq(list.getFirst(), list.getLast()));
                default -> null;
            };
            case "longValue", "intValue", "byteValue", "shortValue", "floatValue", "doubleValue" ->
                    switch (paramCount) {
                        case 0 -> new VirtualMethod(List::getFirst);
                        default -> null;
                    };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> optional(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "isEmpty" -> switch (paramCount) {
                case 0 -> new VirtualMethod(list -> new IsNull(list.getFirst()));
                default -> null;
            };
            case "isPresent" -> switch (paramCount) {
                case 0 -> new VirtualMethod(list -> new IsNotNull(list.getFirst()));
                default -> null;
            };
            default -> null;
        });
    }

    private static Optional<VirtualMethod> map(String methodName, int paramCount) throws DecoderException {
        return ofNullable(switch (methodName) {
            case "containsKey" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new InSet(list.getLast(), new MethodCall(list.getFirst(), MAP_KEY_SET, List.of())));
                default -> null;
            };
            case "containsValue" -> switch (paramCount) {
                case 1 -> new VirtualMethod(list -> new InSet(list.getLast(), new MethodCall(list.getFirst(), MAP_VALUES, List.of())));
                default -> null;
            };
            default -> null;
        });
    }

    /**
     * A no-argument method of {@link Map}, for rewriting a map test as a test on one of its views: {@code containsKey(x)}
     * as {@code keySet().contains(x)} and {@code containsValue(x)} as {@code values().contains(x)}.
     */
    private static Method mapMethod(String name) {
        try {
            return Map.class.getMethod(name);
        } catch (NoSuchMethodException e) {
            // Map has always had keySet() and values(); this can only mean a broken JDK
            throw new IllegalStateException("Map." + name + "() not found", e);
        }
    }

}
