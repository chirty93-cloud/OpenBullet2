import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Run from java/ after a clean verify. Reports static references, not test coverage. */
public class AuditApi {
    private record Method(String owner, String name, MethodTypeDesc descriptor) {
        String label() {
            var parameters = descriptor.parameterList().stream()
                    .map(ClassDesc::displayName).collect(Collectors.joining(", "));
            return simpleName(owner) + "." + name + "(" + parameters + ")";
        }
    }

    private static String simpleName(String internalName) {
        return internalName.substring(internalName.lastIndexOf('/') + 1).replace('$', '.');
    }

    private static Iterable<ClassModel> classes(String module, String directory) throws IOException {
        var target = Path.of(module, "target", directory);
        var parser = ClassFile.of();
        var models = new java.util.ArrayList<ClassModel>();
        try (var files = Files.walk(target)) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                models.add(parser.parse(file));
            }
        }
        return models;
    }

    public static void main(String[] args) throws IOException {
        String module = args.length == 0 ? "rurilib-values" : args[0];
        var references = new HashMap<Method, Set<String>>();
        for (var type : classes(module, "classes")) {
            if (!type.flags().has(AccessFlag.PUBLIC)) continue;
            for (var method : type.methods()) {
                var name = method.methodName().stringValue();
                if (!method.flags().has(AccessFlag.PUBLIC) || method.flags().has(AccessFlag.SYNTHETIC)
                        || method.flags().has(AccessFlag.BRIDGE) || name.startsWith("<")) continue;
                var key = new Method(type.thisClass().asInternalName(), name, method.methodTypeSymbol());
                references.put(key, new TreeSet<>());
            }
        }
        if (references.isEmpty()) throw new IllegalStateException("No public methods found");

        for (var test : classes(module, "test-classes")) {
            var caller = simpleName(test.thisClass().asInternalName());
            for (var method : test.methods()) {
                method.code().ifPresent(code -> code.forEach(element -> {
                    if (element instanceof InvokeInstruction call) {
                        var key = new Method(call.owner().asInternalName(), call.name().stringValue(), call.typeSymbol());
                        var callers = references.get(key);
                        if (callers != null) callers.add(caller);
                    }
                }));
            }
        }

        System.out.println("Method\tDirect callers in test-classes");
        references.entrySet().stream()
                .map(e -> e.getKey().label() + "\t" + (e.getValue().isEmpty() ? "-" : String.join(", ", e.getValue())))
                .sorted().forEach(System.out::println);
        long missing = references.values().stream().filter(Set::isEmpty).count();
        System.err.printf("Public methods: %d, without direct test references: %d%n", references.size(), missing);
    }
}
