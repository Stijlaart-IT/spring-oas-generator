package nl.stijlaartit.spring.oas.generator.serialization;

import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiOperation;
import nl.stijlaartit.spring.oas.generator.domain.file.JavaMethodName;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterModel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static nl.stijlaartit.spring.oas.generator.serialization.ClientSerializer.RESPONSE_ENTITY_SUFFIX;

/**
 * Renames operations whose method name is reserved, or whose methods Java would reject in one interface because they
 * have the signature of an earlier method or of a method of {@link Object}. Other overloads keep their name.
 */
final class OperationMethodNames {

    private record Signature(String name, List<TypeName> erasedParameterTypes) {
    }

    /**
     * Names with a fixed meaning in Java, which no operation gets, whatever its parameters.
     */
    private static final Set<String> RESERVED_NAMES = Set.of("equals", "getClass", "hashCode", "toString");

    /**
     * Final methods of {@link Object}. Their names stay available to operations with parameters.
     */
    private static final Set<Signature> FINAL_OBJECT_METHODS = Stream.of("notify", "notifyAll", "wait")
            .map(name -> new Signature(name, List.of()))
            .collect(Collectors.toUnmodifiableSet());

    private OperationMethodNames() {
    }

    static List<ApiOperation> makeUnique(List<ApiOperation> operations) {
        Set<String> requestedNames = operations.stream()
                .map(operation -> operation.name().value())
                .flatMap(name -> Stream.of(name, name + RESPONSE_ENTITY_SUFFIX))
                .collect(Collectors.toSet());
        Set<Signature> declared = new HashSet<>(FINAL_OBJECT_METHODS);
        List<ApiOperation> result = new ArrayList<>();
        for (ApiOperation operation : operations) {
            List<TypeName> types = erasedParameterTypes(operation);
            String preferred = operation.name().value();
            String name = UniqueNames.allocate(preferred, candidate ->
                    RESERVED_NAMES.contains(candidate)
                            || declared.contains(new Signature(candidate, types))
                            || declared.contains(new Signature(candidate + RESPONSE_ENTITY_SUFFIX, types))
                            // A suffixed name must not take the name of another operation.
                            || !candidate.equals(preferred) && (requestedNames.contains(candidate)
                            || requestedNames.contains(candidate + RESPONSE_ENTITY_SUFFIX)));
            declared.add(new Signature(name, types));
            declared.add(new Signature(name + RESPONSE_ENTITY_SUFFIX, types));
            result.add(name.equals(preferred) ? operation : rename(operation, name));
        }
        return result;
    }

    private static List<TypeName> erasedParameterTypes(ApiOperation operation) {
        return Stream.concat(
                        operation.parameters().stream().map(ParameterModel::type),
                        Stream.ofNullable(operation.requestBody()))
                .map(TypeNameResolver::resolve)
                .map(type -> type instanceof ParameterizedTypeName parameterized ? parameterized.rawType() : type)
                .toList();
    }

    private static ApiOperation rename(ApiOperation operation, String name) {
        return new ApiOperation(new JavaMethodName(name), operation.method(), operation.path(),
                operation.parameters(), operation.requestBody(), operation.responseType(), operation.contentType(),
                operation.accept(), operation.deprecated());
    }
}
