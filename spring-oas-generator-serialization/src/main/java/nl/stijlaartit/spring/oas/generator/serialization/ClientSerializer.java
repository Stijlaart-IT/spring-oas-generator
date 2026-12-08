package nl.stijlaartit.spring.oas.generator.serialization;

import com.palantir.javapoet.AnnotationSpec;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiFile;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiHttpMethod;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiOperation;
import nl.stijlaartit.spring.oas.generator.domain.file.GenerationFile;
import nl.stijlaartit.spring.oas.generator.domain.file.JavaTypeName;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterLocation;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterModel;
import nl.stijlaartit.spring.oas.generator.domain.file.TypeDescriptor;

import javax.lang.model.element.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class ClientSerializer implements GenerationFileSerializer<ApiFile> {

    private static final ClassName GET_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "GetExchange");
    private static final ClassName POST_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "PostExchange");
    private static final ClassName PUT_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "PutExchange");
    private static final ClassName DELETE_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "DeleteExchange");
    private static final ClassName PATCH_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "PatchExchange");
    private static final ClassName HTTP_EXCHANGE = ClassName.get(
            "org.springframework.web.service.annotation", "HttpExchange");

    private static final ClassName PATH_VARIABLE = ClassName.get(
            "org.springframework.web.bind.annotation", "PathVariable");
    private static final ClassName REQUEST_PARAM = ClassName.get(
            "org.springframework.web.bind.annotation", "RequestParam");
    private static final ClassName REQUEST_HEADER = ClassName.get(
            "org.springframework.web.bind.annotation", "RequestHeader");
    private static final ClassName REQUEST_BODY = ClassName.get(
            "org.springframework.web.bind.annotation", "RequestBody");
    private static final ClassName NULLABLE =
            ClassName.get("org.jspecify.annotations", "Nullable");
    private static final ClassName RESPONSE_ENTITY =
            ClassName.get("org.springframework.http", "ResponseEntity");
    private static final ClassName MONO =
            ClassName.get("reactor.core.publisher", "Mono");
    private static final JavaTypeName.Reserved LIST_TYPE_NAME = new JavaTypeName.Reserved("List");
    private static final String APPLICATION_JSON = "application/json";
    private static final String APPLICATION_OCTET_STREAM = "application/octet-stream";
    private static final TypeDescriptor SPRING_RESOURCE_TYPE_DESCRIPTOR =
            TypeDescriptor.qualified("org.springframework.core.io", new JavaTypeName.Generated("Resource"));

    static final String BODY_PARAMETER_NAME = "body";
    static final String RESPONSE_ENTITY_SUFFIX = "ResponseEntity";

    private final String clientPackage;
    private final ClientWriterConfig config;

    public ClientSerializer(String clientPackage, String modelsPackage, ClientWriterConfig config) {
        this.clientPackage = clientPackage;
        this.config = Objects.requireNonNull(config, "config");
    }

    @Override
    public SerializedFile serialize(ApiFile file) {
        return new SerializedFile.Ast(clientPackage, toJavaFile(file));
    }

    @Override
    public boolean supports(GenerationFile generationFile) {
        return generationFile instanceof ApiFile;
    }

    JavaFile toJavaFile(ApiFile file) {
        ApiFile client = new ApiFile(file.name(), OperationMethodNames.makeUnique(file.getOperations()));
        TypeSpec.Builder interfaceBuilder = TypeSpec.interfaceBuilder(client.name())
                .addModifiers(Modifier.PUBLIC)
                .addAnnotation(GeneratedAnnotation.spec());

        QueryParamsObjects queryParamsObjects = config.queryParamsObject()
                ? new QueryParamsObjects(clientPackage, client)
                : null;
        for (ApiOperation operation : client.getOperations()) {
            interfaceBuilder.addMethod(toMethodSpec(operation, false));
            interfaceBuilder.addMethod(toMethodSpec(operation, true));
            if (queryParamsObjects != null) {
                queryParamsObjects.group(operation).ifPresent(group -> {
                    interfaceBuilder.addMethod(group.delegatingMethod(false, resolveReturnType(operation, false)));
                    interfaceBuilder.addMethod(group.delegatingMethod(true, resolveReturnType(operation, true)));
                    interfaceBuilder.addType(group.recordType());
                });
            }
        }

        return JavaFile.builder(clientPackage, interfaceBuilder.build())
                .indent("    ")
                .build();
    }

    private MethodSpec toMethodSpec(ApiOperation operation, boolean responseEntityVariant) {
        String methodName = operation.name().value();
        if (responseEntityVariant) {
            methodName = methodName + RESPONSE_ENTITY_SUFFIX;
        }

        MethodSpec.Builder methodBuilder = MethodSpec.methodBuilder(methodName)
                .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                .addAnnotation(exchangeAnnotation(
                        operation.method(),
                        operation.path(),
                        operation.accept(),
                        operation.contentType() != null ? operation.contentType() : requestContentType(operation)
                ));

        if (operation.deprecated()) {
            methodBuilder.addAnnotation(Deprecated.class);
        }

        methodBuilder.returns(resolveReturnType(operation, responseEntityVariant));

        List<String> parameterNames = parameterNames(operation);
        for (int i = 0; i < parameterNames.size(); i++) {
            methodBuilder.addParameter(toParameterSpec(operation.parameters().get(i), parameterNames.get(i)));
        }

        if (operation.requestBody() != null) {
            methodBuilder.addParameter(
                    ParameterSpec.builder(
                            TypeNameResolver.resolve(operation.requestBody()), BODY_PARAMETER_NAME
                    ).addAnnotation(REQUEST_BODY).build()
            );
        }

        return methodBuilder.build();
    }

    private TypeName resolveReturnType(ApiOperation operation, boolean responseEntityVariant) {
        TypeName baseType = operation.responseType() == null
                ? ClassName.get(Void.class)
                : TypeNameResolver.resolve(operation.responseType());

        if (responseEntityVariant) {
            TypeName boxed = baseType.isPrimitive() ? baseType.box() : baseType;
            TypeName entityType = ParameterizedTypeName.get(RESPONSE_ENTITY, boxed);
            if (config.ioMode() == ClientWriterConfig.IoMode.REACTIVE) {
                return ParameterizedTypeName.get(MONO, entityType);
            }
            return entityType;
        }

        if (operation.responseType() == null) {
            if (config.ioMode() == ClientWriterConfig.IoMode.REACTIVE) {
                return ParameterizedTypeName.get(MONO, baseType);
            }
            return TypeName.VOID;
        }

        if (config.ioMode() == ClientWriterConfig.IoMode.REACTIVE) {
            TypeName boxed = baseType.isPrimitive() ? baseType.box() : baseType;
            return ParameterizedTypeName.get(MONO, boxed);
        }
        return baseType;
    }

    private AnnotationSpec exchangeAnnotation(ApiHttpMethod method, String path, String accept, String contentType) {
        boolean hasContentType = contentType != null && !contentType.isBlank();
        // @GetExchange has no contentType attribute, so such an operation needs the generic annotation.
        boolean generic = method == ApiHttpMethod.GET && hasContentType;
        ClassName annotationType = switch (method) {
            case GET -> generic ? HTTP_EXCHANGE : GET_EXCHANGE;
            case POST -> POST_EXCHANGE;
            case PUT -> PUT_EXCHANGE;
            case DELETE -> DELETE_EXCHANGE;
            case PATCH -> PATCH_EXCHANGE;
        };
        AnnotationSpec.Builder annotationBuilder = AnnotationSpec.builder(annotationType)
                .addMember("value", "$S", path);
        if (generic) {
            annotationBuilder.addMember("method", "$S", method.name());
        }
        if (accept != null && !accept.isBlank()) {
            annotationBuilder.addMember("accept", "$S", accept);
        }
        if (hasContentType) {
            annotationBuilder.addMember("contentType", "$S", contentType);
        }
        return annotationBuilder.build();
    }

    private String requestContentType(ApiOperation operation) {
        if (operation.requestBody() == null) {
            return null;
        }
        if (SPRING_RESOURCE_TYPE_DESCRIPTOR.equals(operation.requestBody())) {
            return APPLICATION_OCTET_STREAM;
        }
        return APPLICATION_JSON;
    }

    private ParameterSpec toParameterSpec(ParameterModel param, String javaName) {
        ClassName annotation = switch (param.location()) {
            case PATH -> PATH_VARIABLE;
            case QUERY -> REQUEST_PARAM;
            case HEADER -> REQUEST_HEADER;
        };

        AnnotationSpec.Builder annotationBuilder = AnnotationSpec.builder(annotation);
        if (!javaName.equals(param.name())) {
            annotationBuilder.addMember("value", "$S", param.name());
        }
        if (param.location() == ParameterLocation.QUERY) {
            if (!param.required()) {
                annotationBuilder.addMember("required", "$L", false);
            } else if (!isListType(param.type())) {
                annotationBuilder.addMember("required", "$L", true);
            }
        }

        ParameterSpec.Builder paramBuilder = ParameterSpec.builder(
                TypeNameResolver.resolve(param.type()),
                javaName
        );

        if (param.location() == ParameterLocation.QUERY && !param.required()) {
            paramBuilder.addAnnotation(AnnotationSpec.builder(NULLABLE).build());
        }

        return paramBuilder.addAnnotation(annotationBuilder.build()).build();
    }

    private boolean isListType(TypeDescriptor type) {
        return "java.util".equals(type.packageName()) && LIST_TYPE_NAME.equals(type.modelName());
    }

    /**
     * The method parameter names of the operation, in the order of its parameters. Parameters that map to the same
     * Java name, or to the name of the request body argument, get a numeric suffix.
     */
    static List<String> parameterNames(ApiOperation operation) {
        return UniqueNames.deduplicate(
                operation.parameters().stream().map(ClientSerializer::parameterName).toList(),
                operation.requestBody() == null ? Set.of() : Set.of(BODY_PARAMETER_NAME));
    }

    static String parameterName(ParameterModel param) {
        return JavaIdentifierUtils.sanitize(toCamelCase(param.name()));
    }

    private static String toCamelCase(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        StringBuilder result = new StringBuilder();
        boolean capitalizeNext = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '_' || c == '-') {
                capitalizeNext = true;
            } else if (capitalizeNext) {
                result.append(Character.toUpperCase(c));
                capitalizeNext = false;
            } else if (i == 0) {
                result.append(Character.toLowerCase(c));
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }
}
