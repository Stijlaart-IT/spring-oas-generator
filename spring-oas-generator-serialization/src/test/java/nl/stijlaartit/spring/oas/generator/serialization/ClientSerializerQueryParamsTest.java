package nl.stijlaartit.spring.oas.generator.serialization;

import nl.stijlaartit.spring.oas.generator.domain.file.ApiFile;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiHttpMethod;
import nl.stijlaartit.spring.oas.generator.domain.file.ApiOperation;
import nl.stijlaartit.spring.oas.generator.domain.file.JavaMethodName;
import nl.stijlaartit.spring.oas.generator.domain.file.JavaTypeName;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterLocation;
import nl.stijlaartit.spring.oas.generator.domain.file.ParameterModel;
import nl.stijlaartit.spring.oas.generator.domain.file.TypeDescriptor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientSerializerQueryParamsTest {

    private static final TypeDescriptor STRING =
            TypeDescriptor.qualified("java.lang", new JavaTypeName.Reserved("String"));
    private static final TypeDescriptor INTEGER =
            TypeDescriptor.qualified("java.lang", new JavaTypeName.Reserved("Integer"));

    @Test
    void keepsOutputUnchangedWhenDisabled() {
        ApiFile client = new ApiFile("ItemsApi", List.of(
                operation("searchItems", null, null, false,
                        query("status", STRING, true),
                        query("max-results", INTEGER, false))));

        String expected = """
                package com.example.client;

                import java.lang.Integer;
                import java.lang.String;
                import java.lang.Void;
                import javax.annotation.processing.Generated;
                import org.jspecify.annotations.Nullable;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.annotation.RequestParam;
                import org.springframework.web.service.annotation.GetExchange;

                @Generated(
                        value = "nl.stijlaartit.generator.engine.Generator",
                        date = "<date>"
                )
                public interface ItemsApi {
                    @GetExchange("/items")
                    void searchItems(@RequestParam(required = true) String status,
                            @Nullable @RequestParam(value = "max-results", required = false) Integer maxResults);

                    @GetExchange("/items")
                    ResponseEntity<Void> searchItemsResponseEntity(@RequestParam(required = true) String status,
                            @Nullable @RequestParam(value = "max-results", required = false) Integer maxResults);
                }
                """;

        assertEquals(expected, withoutDate(serialize(ClientWriterConfig.defaultConfig(), client)));
        assertEquals(expected, withoutDate(serialize(
                new ClientWriterConfig(ClientWriterConfig.IoMode.BLOCKING, false), client)));
    }

    @Test
    void generatesQueryObjectOnlyForTwoOrMoreQueryParameters() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("none", null, null, false),
                operation("one", null, null, false,
                        query("a", STRING, false),
                        new ParameterModel("id", ParameterLocation.PATH, STRING, true),
                        new ParameterModel("trace", ParameterLocation.HEADER, STRING, true)),
                operation("two", null, null, false,
                        query("a", STRING, false),
                        query("b", STRING, false)))));

        assertFalse(source.contains("NoneQueryParams"));
        assertFalse(source.contains("OneQueryParams"));
        assertFalse(source.contains("oneWithQuery"));
        assertTrue(source.contains("record TwoQueryParams("));
        assertTrue(source.contains("default void twoWithQuery(TwoQueryParams query)"));
        assertTrue(source.contains("default ResponseEntity<Void> twoWithQueryResponseEntity(TwoQueryParams query)"));
    }

    @Test
    void insertsQueryObjectAtFirstQueryPositionAndSharesItBetweenVariants() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("searchItems", model("Filter"), model("Item"), false,
                        new ParameterModel("storeId", ParameterLocation.PATH, STRING, true),
                        query("status", STRING, true),
                        new ParameterModel("X-Trace", ParameterLocation.HEADER, STRING, true),
                        query("tag", TypeDescriptor.list(STRING), false)))));

        assertEquals(1, count(source, "record SearchItemsQueryParams("));
        assertTrue(source.contains("""
                    default Item searchItemsWithQuery(String storeId, SearchItemsQueryParams query, String xTrace,
                            Filter body) {
                        Objects.requireNonNull(query, "query");
                        return searchItems(storeId, query.status(), xTrace, query.tag(), body);
                    }
                """), source);
        assertTrue(source.contains(
                "return searchItemsResponseEntity(storeId, query.status(), xTrace, query.tag(), body);"));
        assertTrue(source.contains(
                "record SearchItemsQueryParams(String status, @Nullable List<String> tag)"), source);
        assertTrue(source.contains("Objects.requireNonNull(status, \"Missing required query parameter: status\");"));
        assertFalse(source.contains("requireNonNull(tag"));
        assertFalse(source.contains("com.fasterxml"));
    }

    @Test
    void omitsValidatingConstructorWhenAllParametersAreOptional() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("list", null, STRING, false,
                        query("a", STRING, false),
                        query("b", STRING, false)))));

        assertFalse(source.contains("Missing required"));
    }

    @Test
    void marksDefaultMethodsOfDeprecatedOperationsAsDeprecated() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("old", null, null, true,
                        query("a", STRING, false),
                        query("b", STRING, false)))));

        assertEquals(4, count(source, "@Deprecated"));
        assertTrue(source.contains("@Deprecated\n    default void oldWithQuery("), source);
        assertTrue(source.contains("@Deprecated\n    default ResponseEntity<Void> oldWithQueryResponseEntity("), source);
    }

    @Test
    void returnsDelegatedValueForReactiveOperations() {
        String source = serialize(
                new ClientWriterConfig(ClientWriterConfig.IoMode.REACTIVE, true),
                new ApiFile("ItemsApi", List.of(
                        operation("remove", null, null, false,
                                query("a", STRING, false),
                                query("b", STRING, false)),
                        operation("find", null, STRING, false,
                                query("a", STRING, false),
                                query("b", STRING, false)))));

        assertTrue(source.contains("default Mono<Void> removeWithQuery("));
        assertTrue(source.contains("return remove(query.a(), query.b());"));
        assertTrue(source.contains("default Mono<ResponseEntity<Void>> removeWithQueryResponseEntity("));
        assertTrue(source.contains("default Mono<String> findWithQuery("));
    }

    @Test
    void suffixesJavaUnsafeAndReservedComponentNames() {
        List<ParameterModel> parameters = new ArrayList<>();
        for (String name : List.of("public", "max-results", "1st", "$filter", "filter[name]", "builder", "build",
                "clone", "equals", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString",
                "toString2", "wait", "query", "body")) {
            parameters.add(query(name, STRING, name.length() % 2 == 0));
        }
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                new ApiOperation(new JavaMethodName("search"), ApiHttpMethod.GET, "/items", parameters,
                        null, null, false))));

        assertTrue(source.contains("Builder toString3("), source);
        assertTrue(source.contains("Builder toString2("), source);
        assertTrue(source.contains("Builder builder2("), source);
        assertTrue(source.contains("Missing required query parameter: toString"), source);
    }

    @Test
    void renamesQueryArgumentWhenTheNameIsTaken() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("search", STRING, null, false,
                        new ParameterModel("query", ParameterLocation.PATH, STRING, true),
                        new ParameterModel("query2", ParameterLocation.HEADER, STRING, true),
                        query("body-filter", STRING, false),
                        query("b", STRING, false)))));

        assertTrue(source.replaceAll("\\s+", " ").contains(
                "default void searchWithQuery(String query, String query2, SearchQueryParams query3, String body)"),
                source);
    }

    @Test
    void disambiguatesMethodAndTypeNames() {
        ParameterModel a = query("a", STRING, false);
        ParameterModel b = query("b", model("SearchQueryParams"), false);
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("search", null, null, false, a, b),
                operation("searchWithQuery", null, null, false, a, b),
                operation("searchWithQuery2ResponseEntity", null, null, false),
                operation("Search", null, null, false, a, b))));

        assertTrue(source.contains("default void searchWithQuery3(SearchQueryParams2 query)"), source);
        assertTrue(source.contains("default void searchWithQueryWithQuery(SearchWithQueryQueryParams query)"), source);
        assertTrue(source.contains("record SearchQueryParams3("), source);
    }

    @Test
    void compilesWhenModelsShareNamesWithTypesUsedByTheQueryObject() {
        String source = serialize(enabled(), new ApiFile("ItemsApi", List.of(
                operation("first", null, null, false,
                        query("a", STRING, true),
                        query("b", STRING, false)),
                operation("second", model("Builder"), model("Objects"), false,
                        query("builderValue", model("Builder"), false),
                        query("objects", model("Objects"), true),
                        query("list", TypeDescriptor.list(model("Builder")), false)))));

        assertTrue(source.contains("public static final class Builder2"), source);
    }

    private static ClientWriterConfig enabled() {
        return new ClientWriterConfig(ClientWriterConfig.IoMode.BLOCKING, true);
    }

    private static ApiOperation operation(String name, TypeDescriptor requestBody, TypeDescriptor responseType,
                                          boolean deprecated, ParameterModel... parameters) {
        ApiHttpMethod method = requestBody == null ? ApiHttpMethod.GET : ApiHttpMethod.POST;
        return new ApiOperation(new JavaMethodName(name), method, "/items", List.of(parameters),
                requestBody, responseType, deprecated);
    }

    private static ParameterModel query(String name, TypeDescriptor type, boolean required) {
        return new ParameterModel(name, ParameterLocation.QUERY, type, required);
    }

    private static TypeDescriptor model(String name) {
        return TypeDescriptor.qualified("com.example.models", new JavaTypeName.Generated(name));
    }

    private static String serialize(ClientWriterConfig config, ApiFile client) {
        return new ClientSerializer("com.example.client", "com.example.models", config)
                .toJavaFile(client)
                .toString();
    }

    private static String withoutDate(String source) {
        return source.replaceAll("date = \"[^\"]+\"", "date = \"<date>\"");
    }

    private static int count(String source, String part) {
        return source.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }
}
