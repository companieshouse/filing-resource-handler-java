package uk.gov.companieshouse.filingresourcehandler.pact;

import static org.assertj.core.api.Assertions.assertThat;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import uk.gov.companieshouse.api.model.transaction.Resource;
import uk.gov.companieshouse.api.model.transaction.Transaction;

/**
 * Two contracts for the same PATCH endpoint, differing only in whether the transaction resource carries a {@code links}
 * object. Together they demonstrate a passing and a failing provider verification from a single pact file.
 *
 * <ul>
 *   <li><strong>WORKING</strong> — "a PATCH with a resource that includes the links object". The provider's
 *       {@code jsonHasPayableResource(..)} finds a links map, so {@code getLinks().containsKey("costs")} is safe and the
 *       controller returns 204. Verification passes.</li>
 *   <li><strong>BROKEN</strong> — "a PATCH with a resource that omits the links object". {@code getLinks()} returns
 *       {@code null}, the provider throws {@link NullPointerException}, which is mapped to 500. The contract expects 204, so
 *       verification fails.</li>
 * </ul>
 *
 * <p>Neither body is hand-written: both are serialised from the real {@link Transaction} and {@link Resource} classes in
 * {@code api-sdk-java} via {@link #patchRequestBody(boolean)}, which builds the contract and drives the call. The consumer
 * side therefore always passes — whatever the SDK produces <em>is</em> the contract — and the difference surfaces only when
 * {@code transaction-api} replays the interactions.
 *
 * <p>That is the point of the demo: a change to {@code Transaction} in {@code api-sdk-java} shows up as a broken contract on
 * the provider, not as a red test here.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = TransactionApiResourceLinksContractTest.PROVIDER)
class TransactionApiResourceLinksContractTest {

    static final String PROVIDER = "transaction-api";
    static final String CONSUMER = "filing-resource-handler-resources";

    private static final String PATCH_PATH = "/private/transactions/987654";
    private static final String RESOURCE_ID = "87qwerty";
    private static final String KIND = "transaction#accounts";
    private static final String RESOURCE_LINK = "/transactions/987654/accounts/87qwerty";
    private static final String MERGE_PATCH_JSON = "application/merge-patch+json";

    /** Mirrors the mapper inside {@link Transaction}, so the contract reflects real SDK serialisation. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * Builds the PATCH body straight from the SDK model. Whatever these classes serialise to becomes the contract, so an
     * api-sdk-java change flows through to the published pact and on to the provider.
     *
     * @param withLinks when {@code true} the resource carries a {@code links} object; when {@code false} {@code links} is left
     *                  unset and the SDK omits the key entirely
     */
    private static String patchRequestBody(boolean withLinks) throws JsonProcessingException {
        Resource resource = new Resource();
        resource.setKind(KIND);
        if (withLinks) {
            resource.setLinks(Map.of("resource", RESOURCE_LINK));
        }
        // when withLinks is false, links stays null and the SDK omits it entirely

        Transaction transaction = new Transaction();
        transaction.setResources(Map.of(RESOURCE_ID, resource));

        return OBJECT_MAPPER.writeValueAsString(transaction);
    }

    // ------------------------------------------------------------------
    // WORKING scenario - resource includes links, provider returns 204
    // ------------------------------------------------------------------

    @Pact(consumer = CONSUMER, provider = PROVIDER)
    public V4Pact patchResourceWithLinks(PactDslWithProvider builder) throws JsonProcessingException {
        return builder
                .given("a transaction 987654 exists that can be patched")
                .uponReceiving("a PATCH with a resource that includes the links object")
                .path(PATCH_PATH)
                .method("PATCH")
                .matchQuery("force", "true", "true")
                .headers("Content-Type", MERGE_PATCH_JSON)
                .body(patchRequestBody(true), MERGE_PATCH_JSON)
                .willRespondWith()
                .status(204)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "patchResourceWithLinks")
    void consumerSendsResourceWithLinks(MockServer mockServer) throws Exception {
        String requestBody = patchRequestBody(true);

        HttpResponse<String> response = sendPatch(mockServer, requestBody);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(requestBody).contains("\"links\"");
    }

    // ------------------------------------------------------------------
    // BROKEN scenario - resource omits links, provider NPEs and returns 500
    // ------------------------------------------------------------------

    @Pact(consumer = CONSUMER, provider = PROVIDER)
    public V4Pact patchResourceWithoutLinks(PactDslWithProvider builder) throws JsonProcessingException {
        return builder
                .given("a transaction 987654 exists that can be patched")
                .uponReceiving("a PATCH with a resource that omits the links object")
                .path(PATCH_PATH)
                .method("PATCH")
                .matchQuery("force", "true", "true")
                .headers("Content-Type", MERGE_PATCH_JSON)
                // exact body, generated from the SDK model - no matchers, so the provider
                // must cope with precisely this shape when the interaction is replayed
                .body(patchRequestBody(false), MERGE_PATCH_JSON)
                .willRespondWith()
                .status(204)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "patchResourceWithoutLinks")
    void consumerSendsResourceWithoutLinks(MockServer mockServer) throws Exception {
        // given - the same SDK-generated body that the contract was built from
        String requestBody = patchRequestBody(false);

        // when
        HttpResponse<String> response = sendPatch(mockServer, requestBody);

        // then - consumer side stays green; the contract simply records what the SDK emits
        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(requestBody).doesNotContain("\"links\"");
    }

    private HttpResponse<String> sendPatch(MockServer mockServer, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(mockServer.getUrl() + PATCH_PATH + "?force=true"))
                .header("Content-Type", MERGE_PATCH_JSON)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }
}
