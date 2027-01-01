/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Telegram's own names for what the extension reaches by reflection.
 *
 * <p>From 13.2, R8 renames most of Telegram's {@code org.telegram.messenger} classes along with
 * their fields and methods, and drops the R classes for literal ids. 13.5 renames most of
 * {@code org.telegram.tgnet} too. The patch rewrites each of those class names the extension spells
 * out to the build's, and fills {@link #table()} with the build's name of every renamed member,
 * every resource the extension names and every renamed API class. A lookup here takes the source
 * name and finds the build's on the class or the nearest supertype that has one. An unpatched build
 * and the unit tests have no table, so there every name stands for itself.
 */
public final class HostNames {
    private HostNames() {}

    private static final String MESSENGER_R = "org.telegram.messenger.R$";
    private static final String API_PACKAGE = "org.telegram.tgnet.";
    private static final String TLRPC = "TLRPC$";

    /** The TLObject 13.5 hands over where an answer is one of its enums, which yes and no now are. */
    private static final String ENUM_OBJECT = "org.telegram.tgnet.TLEnumObject";

    /** The field in which a class R8 merged from several says which of them an object is. */
    private static final String SELECTOR = "a";

    private static volatile Names names;

    /**
     * The build's names, one per line: {@code m <owner> <name> (<parameters>) <build name>},
     * {@code f <owner> <name> <build name>}, {@code r <type> <name> <hex id>} and
     * {@code c <build class> <API class> [selector]}, owners as {@link Class#getName()} gives them
     * and API classes by their source names past {@code org.telegram.tgnet.}. The patch replaces
     * this body; unpatched it is empty.
     */
    static String table() {
        return "";
    }

    /** {@link Class#getMethod} by the source name. */
    public static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getMethod(methodName(type, name, parameters), parameters);
    }

    /** {@link Class#getDeclaredMethod} by the source name. */
    public static Method declaredMethod(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getDeclaredMethod(methodName(type, name, parameters), parameters);
    }

    /** {@link Class#getField} by the source name. */
    public static Field field(Class<?> type, String name) throws NoSuchFieldException {
        return type.getField(fieldName(type, name));
    }

    /**
     * The static int {@code name} of {@code type} by the source name, or {@code inlined} when the build
     * has no such field: R8 drops a constant once every reader holds a copy of its value (13.4's
     * NotificationCenter.updateInterfaces).
     */
    public static int intConstant(Class<?> type, String name, int inlined) throws IllegalAccessException {
        Field found;
        try {
            found = field(type, name);
        } catch (NoSuchFieldException dropped) {
            return inlined;
        }
        return found.getInt(null);
    }

    /**
     * {@code target.getter()} by the source name, or the field it returns when the build has no such
     * getter: R8 drops a getter once every caller reads its field instead (13.4's
     * MessagesStorage.getStorageQueue() and getDatabase()).
     */
    public static Object getterOrField(Object target, String getter, String field) throws ReflectiveOperationException {
        Method found;
        try {
            found = method(target.getClass(), getter);
        } catch (NoSuchMethodException dropped) {
            return field(target.getClass(), field).get(target);
        }
        return found.invoke(target);
    }

    /** {@link Class#getDeclaredField} by the source name. */
    public static Field declaredField(Class<?> type, String name) throws NoSuchFieldException {
        return type.getDeclaredField(fieldName(type, name));
    }

    /**
     * The id of Telegram's resource {@code type/name}: the build's literal when R8 inlined it, or
     * else the field of its R class.
     */
    public static int resource(ClassLoader loader, String type, String name) throws ReflectiveOperationException {
        Integer id = names().resources.get(type + '/' + name);
        if (id != null) return id;
        return Class.forName(MESSENGER_R + type, true, loader).getField(name).getInt(null);
    }

    /**
     * What {@code Class#getName()} gave for the API object {@code value} before R8 renamed its class:
     * {@code org.telegram.tgnet.TLRPC$TL_message}. A class the build adds without a source name, an
     * older layer's say, answers with the nearest superclass that has one.
     */
    public static String apiClassName(Object value) {
        Object constant = enumConstant(value);
        if (constant instanceof Enum) return API_PACKAGE + TLRPC + "TL_" + ((Enum<?>) constant).name();
        Names table = names();
        for (Class<?> type = value.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().startsWith(API_PACKAGE)) return type.getName();
            List<String> sources = table.apiSources.get(type.getName());
            if (sources != null) return API_PACKAGE + sources.get(sources.size() == 1 ? 0 : selector(type, value));
        }
        return value.getClass().getName();
    }

    /** {@link #apiClassName} past its outer class: {@code TL_message}. */
    public static String apiName(Object value) {
        String name = apiClassName(value);
        return name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
    }

    /** The API class {@code TLRPC$<name>}, for a name put together at run time. */
    public static Class<?> apiClass(ClassLoader loader, String name) throws ClassNotFoundException {
        ApiClass built = names().apiClasses.get(TLRPC + name);
        return Class.forName(built == null ? API_PACKAGE + TLRPC + name : built.name, true, loader);
    }

    public static Object newApi(ClassLoader loader, String name) throws ReflectiveOperationException {
        ApiClass built = names().apiClasses.get(TLRPC + name);
        Class<?> type = apiClass(loader, name);
        if (built == null || built.selector == null) return type.getConstructor().newInstance();
        return type.getConstructor(byte.class).newInstance(built.selector);
    }

    /** The enum constant an API object is or stands for, or null. */
    private static Object enumConstant(Object value) {
        if (value instanceof Enum) return value;
        if (!ENUM_OBJECT.equals(value.getClass().getName())) return null;
        try {
            return value.getClass().getField("value").get(value);
        } catch (ReflectiveOperationException changed) {
            return null;
        }
    }

    private static int selector(Class<?> type, Object value) {
        try {
            Field field = type.getDeclaredField(SELECTOR);
            field.setAccessible(true);
            return field.getByte(value);
        } catch (ReflectiveOperationException changed) {
            return 0;
        }
    }

    /** Whether {@code method} is the one the source calls {@code name}, for a scan over a class's methods. */
    public static boolean named(Method method, String name) {
        return method.getName().equals(methodName(method.getDeclaringClass(), name, method.getParameterTypes()));
    }

    /** The build's name of the method, or {@code name} when the build kept it. */
    public static String methodName(Class<?> type, String name, Class<?>... parameters) {
        Names table = names();
        if (table.methods.isEmpty()) return name;
        String wanted = parameterDescriptor(parameters);
        for (Class<?> owner : supertypes(type)) {
            List<String[]> overloads = table.methods.get(owner.getName() + ' ' + name);
            if (overloads == null) continue;
            for (String[] overload : overloads) {
                if (overload[0].equals(wanted)) return overload[1];
            }
        }
        return name;
    }

    /** The build's name of the field, or {@code name} when the build kept it. */
    public static String fieldName(Class<?> type, String name) {
        Names table = names();
        if (table.fields.isEmpty()) return name;
        for (Class<?> owner : supertypes(type)) {
            String renamed = table.fields.get(owner.getName() + ' ' + name);
            if (renamed != null) return renamed;
        }
        return name;
    }

    /** The class, then its superclasses and interfaces, nearest first. */
    private static List<Class<?>> supertypes(Class<?> type) {
        List<Class<?>> out = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        ArrayDeque<Class<?>> queue = new ArrayDeque<>();
        queue.add(type);
        while (!queue.isEmpty()) {
            Class<?> next = queue.poll();
            if (!seen.add(next)) continue;
            out.add(next);
            if (next.getSuperclass() != null) queue.add(next.getSuperclass());
            Collections.addAll(queue, next.getInterfaces());
        }
        return out;
    }

    static String parameterDescriptor(Class<?>... parameters) {
        StringBuilder out = new StringBuilder("(");
        for (Class<?> parameter : parameters) out.append(descriptor(parameter));
        return out.append(')').toString();
    }

    private static String descriptor(Class<?> type) {
        if (type.isArray()) return type.getName().replace('.', '/');
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        if (type == void.class) return "V";
        return 'L' + type.getName().replace('.', '/') + ';';
    }

    private static Names names() {
        Names loaded = names;
        if (loaded == null) {
            synchronized (HostNames.class) {
                loaded = names;
                if (loaded == null) names = loaded = Names.parse(table());
            }
        }
        return loaded;
    }

    /** Reads {@code table} in place of the patched one, for the unit tests. Null goes back to the build's. */
    static void useTable(String table) {
        synchronized (HostNames.class) {
            names = table == null ? null : Names.parse(table);
        }
    }

    private static final class ApiClass {
        final String name;
        final Byte selector;

        ApiClass(String name, Byte selector) {
            this.name = name;
            this.selector = selector;
        }
    }

    private static final class Names {
        final Map<String, List<String[]>> methods = new HashMap<>();
        final Map<String, String> fields = new HashMap<>();
        final Map<String, Integer> resources = new HashMap<>();

        /** The build's class for each API class it renamed. */
        final Map<String, ApiClass> apiClasses = new HashMap<>();

        /** The API class, or each in the order of its selector, that a class of the build stands for. */
        final Map<String, List<String>> apiSources = new HashMap<>();

        static Names parse(String table) {
            Names out = new Names();
            if (table == null) return out;
            for (String line : table.split("\n")) {
                String[] p = line.split(" ");
                if (p.length < 3) continue;
                switch (p[0]) {
                    case "c":
                        out.apiClasses.put(p[2], new ApiClass(p[1], p.length > 3 ? Byte.valueOf(p[3]) : null));
                        List<String> sources = out.apiSources.get(p[1]);
                        if (sources == null) out.apiSources.put(p[1], sources = new ArrayList<>(1));
                        sources.add(p[2]);
                        break;
                    case "m":
                        if (p.length < 5) break;
                        List<String[]> overloads = out.methods.get(p[1] + ' ' + p[2]);
                        if (overloads == null) out.methods.put(p[1] + ' ' + p[2], overloads = new ArrayList<>(1));
                        overloads.add(new String[] {p[3], p[4]});
                        break;
                    case "f":
                        if (p.length < 4) break;
                        out.fields.put(p[1] + ' ' + p[2], p[3]);
                        break;
                    case "r":
                        if (p.length < 4) break;
                        try {
                            out.resources.put(p[1] + '/' + p[2], (int) Long.parseLong(p[3], 16));
                        } catch (NumberFormatException ignored) {
                            // A malformed row names nothing; the R class lookup still runs.
                        }
                        break;
                    default:
                        break;
                }
            }
            return out;
        }
    }
}
