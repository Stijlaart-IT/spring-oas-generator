package nl.stijlaartit.spring.oas.generator.serialization;

import com.palantir.javapoet.AnnotationSpec;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiFile;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiOperation;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterLocation;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterModel;
import nl.stijlaartit.spring.oas.generator.domain.file.TypeDescriptor;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static nl.stijlaartit.spring.oas.generator.serialization.ClientSerializer.RESPONSE_ENTITY_SUFFIX;

/**
 * Groups the query parameters of an operation into a record nested in the API interface.
 * <p>
 * Names are allocated per interface, so one instance must be used for all operations of one {@link ApiFile}.
 */
final class QueryParamsObjects {

    private static final int MINIMUM_QUERY_PARAMETERS = 2;
    private static final ClassName NULLABLE = ClassName.get("org.jspecify.annotations", "Nullable");

    /**
     * Component names that cannot be used by a record accessor, a builder setter, or clash with {@code builder()}.
     */
    private static final Set<String> RESERVED_COMPONENT_NAMES = Set.of(
            "builder", "clone", "equals", "finalize", "getClass", "hashCode", "notify", "notifyAll",
            "toString", "wait");

    private final ClassName interfaceName;
    private final String builderTypeName;
    private final CodeBlock objectsClass;
    private final Set<String> methodNames = new HashSet<>();
    // Case-insensitive, because class files of nested types must not collide on case-insensitive file systems.
    private final Set<String> typeNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

    QueryParamsObjects(String clientPackage, ApiFile client) {
        this.interfaceName = ClassName.get(clientPackage, client.name());
        typeNames.add(client.name());
        for (ApiOperation operation : client.getOperations()) {
            methodNames.add(operation.name().value());
            methodNames.add(operation.name().value() + RESPONSE_ENTITY_SUFFIX);
            // A nested type must not shadow a type that the interface refers to.
            operation.parameters().forEach(parameter -> reserveTypeNames(parameter.type()));
            reserveTypeNames(operation.requestBody());
            reserveTypeNames(operation.responseType());
        }
        // A model with the same name as the builder, or as java.util.Objects, must stay usable by its simple name.
        this.builderTypeName = UniqueNames.allocate("Builder", typeNames::contains);
        this.objectsClass = typeNames.contains("Objects")
                ? CodeBlock.of("$L", Objects.class.getCanonicalName())
                : CodeBlock.of("$T", Objects.class);
    }

    Optional<Group> group(ApiOperation operation) {
        List<ParameterModel> queryParameters = operation.parameters().stream()
                .filter(parameter -> parameter.location() == ParameterLocation.QUERY)
                .toList();
        if (queryParameters.size() < MINIMUM_QUERY_PARAMETERS) {
            return Optional.empty();
        }

        String operationName = operation.name().value();
        String typeName = UniqueNames.allocate(
                Character.toUpperCase(operationName.charAt(0)) + operationName.substring(1) + "QueryParams",
                typeNames::contains);
        typeNames.add(typeName);

        String methodName = UniqueNames.allocate(
                operationName + "WithQuery",
                name -> methodNames.contains(name) || methodNames.contains(name + RESPONSE_ENTITY_SUFFIX));
        methodNames.add(methodName);
        methodNames.add(methodName + RESPONSE_ENTITY_SUFFIX);

        return Optional.of(new Group(
                operation,
                interfaceName.nestedClass(typeName),
                methodName,
                argumentName(operation),
                components(queryParameters),
                builderTypeName,
                objectsClass));
    }

    private void reserveTypeNames(TypeDescriptor type) {
        if (type == null) {
            return;
        }
        typeNames.add(type.modelName().value());
        type.generics().forEach(this::reserveTypeNames);
    }

    private static String argumentName(ApiOperation operation) {
        List<String> parameterNames = ClientSerializer.parameterNames(operation);
        Set<String> otherArguments = new HashSet<>();
        for (int i = 0; i < parameterNames.size(); i++) {
            if (operation.parameters().get(i).location() != ParameterLocation.QUERY) {
                otherArguments.add(parameterNames.get(i));
            }
        }
        if (operation.requestBody() != null) {
            otherArguments.add(ClientSerializer.BODY_PARAMETER_NAME);
        }
        return UniqueNames.allocate("query", otherArguments::contains);
    }

    private static List<Component> components(List<ParameterModel> queryParameters) {
        List<String> names = UniqueNames.deduplicate(
                queryParameters.stream().map(ClientSerializer::parameterName).toList(),
                RESERVED_COMPONENT_NAMES);
        List<Component> components = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            components.add(new Component(names.get(i), queryParameters.get(i)));
        }
        return components;
    }

    private record Component(String name, ParameterModel parameter) {

        TypeName type() {
            return TypeNameResolver.resolve(parameter.type());
        }

        /**
         * The type, annotated with {@code @Nullable} when the parameter is optional. A type annotation stays valid
         * when the type has to be written fully qualified.
         */
        TypeName declaredType() {
            return parameter.required() ? type() : type().annotated(AnnotationSpec.builder(NULLABLE).build());
        }
    }

    record Group(ApiOperation operation,
                 ClassName type,
                 String methodName,
                 String argumentName,
                 List<Component> components,
                 String builderTypeName,
                 CodeBlock objectsClass) {

        /**
         * A default method that unpacks the query object and calls the annotated method.
         */
        MethodSpec delegatingMethod(boolean responseEntityVariant, TypeName returnType) {
            String suffix = responseEntityVariant ? RESPONSE_ENTITY_SUFFIX : "";
            MethodSpec.Builder method = MethodSpec.methodBuilder(methodName + suffix)
                    .addModifiers(Modifier.PUBLIC, Modifier.DEFAULT)
                    .returns(returnType);
            if (operation.deprecated()) {
                method.addAnnotation(Deprecated.class);
            }

            List<CodeBlock> arguments = new ArrayList<>();
            int componentIndex = 0;
            List<String> parameterNames = ClientSerializer.parameterNames(operation);
            for (int i = 0; i < parameterNames.size(); i++) {
                ParameterModel parameter = operation.parameters().get(i);
                if (parameter.location() == ParameterLocation.QUERY) {
                    if (componentIndex == 0) {
                        method.addParameter(type, argumentName);
                    }
                    arguments.add(CodeBlock.of("$N.$N()", argumentName, components.get(componentIndex++).name()));
                } else {
                    String name = parameterNames.get(i);
                    method.addParameter(TypeNameResolver.resolve(parameter.type()), name);
                    arguments.add(CodeBlock.of("$N", name));
                }
            }
            if (operation.requestBody() != null) {
                method.addParameter(TypeNameResolver.resolve(operation.requestBody()),
                        ClientSerializer.BODY_PARAMETER_NAME);
                arguments.add(CodeBlock.of("$N", ClientSerializer.BODY_PARAMETER_NAME));
            }

            method.addStatement("$L.requireNonNull($N, $S)", objectsClass, argumentName, argumentName);
            method.addStatement(returnType.equals(TypeName.VOID) ? "$L($L)" : "return $L($L)",
                    operation.name().value() + suffix,
                    CodeBlock.join(arguments, ", "));
            return method.build();
        }

        TypeSpec recordType() {
            MethodSpec.Builder recordConstructor = MethodSpec.constructorBuilder();
            for (Component component : components) {
                recordConstructor.addParameter(component.declaredType(), component.name());
            }

            ClassName builderType = type.nestedClass(builderTypeName);
            TypeSpec.Builder record = TypeSpec.recordBuilder(type.simpleName())
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .recordConstructor(recordConstructor.build());

            if (components.stream().anyMatch(component -> component.parameter().required())) {
                record.addMethod(validatingConstructor());
            }

            return record
                    .addMethod(MethodSpec.methodBuilder("builder")
                            .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                            .returns(builderType)
                            .addStatement("return new $T()", builderType)
                            .build())
                    .addType(builder(builderType))
                    .build();
        }

        private MethodSpec validatingConstructor() {
            MethodSpec.Builder constructor = MethodSpec.compactConstructorBuilder()
                    .addModifiers(Modifier.PUBLIC);
            for (Component component : components) {
                if (component.parameter().required()) {
                    constructor.addStatement("$L.requireNonNull($N, $S)", objectsClass, component.name(),
                            "Missing required query parameter: " + component.parameter().name());
                }
            }
            return constructor.build();
        }

        private TypeSpec builder(ClassName builderType) {
            TypeSpec.Builder builder = TypeSpec.classBuilder(builderTypeName)
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL);
            for (Component component : components) {
                builder.addField(FieldSpec.builder(
                                component.type().annotated(AnnotationSpec.builder(NULLABLE).build()),
                                component.name(),
                                Modifier.PRIVATE)
                        .build());
                builder.addMethod(MethodSpec.methodBuilder(component.name())
                        .addModifiers(Modifier.PUBLIC)
                        .returns(builderType)
                        .addParameter(ParameterSpec.builder(component.declaredType(), component.name()).build())
                        .addStatement("this.$N = $N", component.name(), component.name())
                        .addStatement("return this")
                        .build());
            }
            CodeBlock fields = components.stream()
                    .map(component -> CodeBlock.of("$N", component.name()))
                    .collect(CodeBlock.joining(", "));
            return builder
                    .addMethod(MethodSpec.methodBuilder("build")
                            .addModifiers(Modifier.PUBLIC)
                            .returns(type)
                            .addStatement("return new $T($L)", type, fields)
                            .build())
                    .build();
        }
    }
}
