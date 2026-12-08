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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientSerializerNameClashTest {

    private static final TypeDescriptor STRING =
            TypeDescriptor.qualified("java.lang", new JavaTypeName.Reserved("String"));

    @Test
    void declaresContentTypeOfGetWithRequestBodyOnHttpExchange() {
        String source = serialize(false, operation(ApiHttpMethod.GET, STRING)).replaceAll("\\s+", " ");

        assertTrue(source.contains(
                "@HttpExchange( value = \"/items\", method = \"GET\", contentType = \"application/json\" )"), source);
    }

    @Test
    void suffixesParametersThatShareAJavaName() {
        String source = serialize(false, operation(ApiHttpMethod.GET, null,
                parameter("user_id", ParameterLocation.QUERY),
                parameter("userId", ParameterLocation.QUERY),
                parameter("userId2", ParameterLocation.QUERY),
                parameter("id", ParameterLocation.PATH),
                parameter("id", ParameterLocation.QUERY),
                parameter("id", ParameterLocation.HEADER)));

        String flat = source.replaceAll("\\s+", " ");
        assertTrue(flat.contains("@RequestParam(value = \"user_id\", required = true) String userId,"), source);
        assertTrue(flat.contains("@RequestParam(value = \"userId\", required = true) String userId3,"), source);
        assertTrue(flat.contains("@RequestParam(required = true) String userId2,"), source);
        assertTrue(flat.contains("@PathVariable String id,"), source);
        assertTrue(flat.contains("@RequestParam(value = \"id\", required = true) String id2,"), source);
        assertTrue(flat.contains("@RequestHeader(\"id\") String id3)"), source);
    }

    @Test
    void suffixesParameterNamedLikeTheRequestBody() {
        String source = serialize(false, operation(ApiHttpMethod.POST, STRING,
                parameter("body", ParameterLocation.QUERY)));

        String flat = source.replaceAll("\\s+", " ");
        assertTrue(flat.contains(
                "@RequestParam(value = \"body\", required = true) String body2, @RequestBody String body)"), source);
    }

    @Test
    void delegatesQueryObjectToSuffixedParameters() {
        String source = serialize(true, operation(ApiHttpMethod.POST, STRING,
                parameter("query", ParameterLocation.PATH),
                parameter("query", ParameterLocation.HEADER),
                parameter("body", ParameterLocation.HEADER),
                parameter("user_id", ParameterLocation.QUERY),
                parameter("userId", ParameterLocation.QUERY)));

        String flat = source.replaceAll("\\s+", " ");
        assertTrue(flat.contains("default void searchWithQuery(String query, String query2, String body2, "
                + "SearchQueryParams query3, String body)"), source);
        assertTrue(flat.contains("search(query, query2, body2, query3.userId(), query3.userId2(), body);"), source);
    }

    @Test
    void suffixesOperationsThatWouldDeclareTheSameMethod() {
        String source = serialize(false,
                named("getUser", "/a"), named("getUser", "/b"), named("getUser2", "/c"));

        assertEquals(List.of("getUser", "getUserResponseEntity", "getUser3", "getUser3ResponseEntity",
                "getUser2", "getUser2ResponseEntity"), methodNames(source));
    }

    @Test
    void suffixesOperationNamedLikeTheResponseEntityVariantOfAnother() {
        String source = serialize(false, named("find", "/a"), named("findResponseEntity", "/b"));

        assertEquals(List.of("find", "findResponseEntity", "findResponseEntity2",
                "findResponseEntity2ResponseEntity"), methodNames(source));
    }

    @Test
    void suffixesOperationWhoseResponseEntityVariantIsTaken() {
        String source = serialize(false, named("findResponseEntity", "/a"), named("find", "/b"));

        assertEquals(List.of("findResponseEntity", "findResponseEntityResponseEntity", "find2",
                "find2ResponseEntity"), methodNames(source));
    }

    @Test
    void keepsOverloadsThatJavaAccepts() {
        String source = serialize(false,
                named("get", "/a", parameter("id", ParameterLocation.QUERY)),
                named("get", "/b"));

        assertEquals(List.of("get", "getResponseEntity", "get", "getResponseEntity"), methodNames(source));
    }

    @Test
    void suffixesOverloadsThatOnlyDifferInTypeArguments() {
        String source = serialize(false,
                named("get", "/a", new ParameterModel("id", ParameterLocation.QUERY,
                        TypeDescriptor.list(STRING), true)),
                named("get", "/b", new ParameterModel("id", ParameterLocation.QUERY,
                        TypeDescriptor.list(TypeDescriptor.qualified("java.lang",
                                new JavaTypeName.Reserved("Integer"))), true)));

        assertEquals(List.of("get", "getResponseEntity", "get2", "get2ResponseEntity"), methodNames(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {"equals", "getClass", "hashCode", "toString"})
    void neverNamesAMethodAfterAReservedName(String name) {
        String source = serialize(false,
                named(name, "/a"),
                named(name, "/b", parameter("id", ParameterLocation.QUERY)));

        assertEquals(List.of(name + "2", name + "2ResponseEntity", name + "2", name + "2ResponseEntity"),
                methodNames(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {"notify", "notifyAll", "wait"})
    void suffixesFinalMethodOfObjectOnlyWithoutParameters(String name) {
        String source = serialize(false,
                named(name, "/a"),
                named(name, "/b", parameter("id", ParameterLocation.QUERY)));

        assertEquals(List.of(name + "2", name + "2ResponseEntity", name, name + "ResponseEntity"),
                methodNames(source));
    }

    @Test
    void delegatesQueryObjectToSuffixedMethod() {
        ParameterModel[] parameters = {
                parameter("a", ParameterLocation.QUERY), parameter("b", ParameterLocation.QUERY)};
        String source = serialize(true, named("search", "/a", parameters), named("search", "/b", parameters));

        assertTrue(source.contains("default void search2WithQuery(Search2QueryParams query)"), source);
        assertTrue(source.contains("search2(query.a(), query.b());"), source);
        assertTrue(source.contains("search2ResponseEntity(query.a(), query.b());"), source);
    }

    private static ApiOperation named(String name, String path, ParameterModel... parameters) {
        return new ApiOperation(new JavaMethodName(name), ApiHttpMethod.GET, path, List.of(parameters),
                null, null, false);
    }

    private static List<String> methodNames(String source) {
        return Pattern.compile("(?m)^    (?:void|ResponseEntity<Void>) (\\w+)\\(")
                .matcher(source)
                .results()
                .map(result -> result.group(1))
                .toList();
    }

    private static ApiOperation operation(ApiHttpMethod method, TypeDescriptor requestBody,
                                          ParameterModel... parameters) {
        return new ApiOperation(new JavaMethodName("search"), method, "/items", List.of(parameters),
                requestBody, null, false);
    }

    private static ParameterModel parameter(String name, ParameterLocation location) {
        return new ParameterModel(name, location, STRING, true);
    }

    private static String serialize(boolean queryParamsObject, ApiOperation... operations) {
        return new ClientSerializer("com.example.client", "com.example.models",
                new ClientWriterConfig(ClientWriterConfig.IoMode.BLOCKING, queryParamsObject))
                .toJavaFile(new ApiFile("ItemsApi", List.of(operations)))
                .toString();
    }
}
