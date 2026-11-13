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
 * Contract for the PATCH the consumer sends when a transaction resource is written back without a {@code links} object — only
 * {@code kind} is present on the resource.
 *
 * <p><strong>This is a provider-breaking demonstration.</strong> The expected request body is not hand-written: it is
 * serialised from the real {@link Transaction} and {@link Resource} classes in {@code api-sdk-java}, via
 * {@link #patchRequestBody()}, which is used both to build the contract and to drive the call. The consumer test therefore
 * always passes — whatever the SDK produces <em>is</em> the contract.
 *
 * <p>The consequence is that the published contract tracks the SDK model. Because the current SDK omits {@code links}, the
 * generated pact asks {@code transaction-api} to accept:
 *
 * <pre>
 *   {"resources":{"87qwerty":{"kind":"transaction#accounts"}}}
 * </pre>
 *
 * <p>When the provider replays that interaction against its real controller and it cannot handle a resource with no
 * {@code links}, <em>provider verification</em> fails. That is the point: a change to {@code Transaction} in
 * {@code api-sdk-java} surfaces as a broken contract on the provider side, not as a red test here.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = TransactionApiResourceLinksContractTest.PROVIDER)
class TransactionApiResourceLinksContractTest {

    static final String PROVIDER = "transaction-api";
    static final String CONSUMER = "filing-resource-handler-resources";

    private static final String PATCH_PATH = "/private/transactions/987654";
    private static final String RESOURCE_ID = "87qwerty";
    private static final String KIND = "transaction#accounts";
    private static final String MERGE_PATCH_JSON = "application/merge-patch+json";

    /** Mirrors the mapper inside {@link Transaction}, so the contract reflects real SDK serialisation. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * Builds the PATCH body straight from the SDK model. Whatever these classes serialise to becomes the contract, so an
     * api-sdk-java change flows through to the published pact and on to the provider.
     */
    private static String patchRequestBody() throws JsonProcessingException {
        Resource resource = new Resource();
        resource.setKind(KIND);
        // links is deliberately left unset - the SDK omits it entirely

        Transaction transaction = new Transaction();
        transaction.setResources(Map.of(RESOURCE_ID, resource));

        return OBJECT_MAPPER.writeValueAsString(transaction);
    }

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
                .body(patchRequestBody(), MERGE_PATCH_JSON)
                .willRespondWith()
                .status(204)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "patchResourceWithoutLinks")
    void consumerSendsResourceWithoutLinks(MockServer mockServer) throws Exception {
        // given - the same SDK-generated body that the contract was built from
        String requestBody = patchRequestBody();

        // when
        HttpResponse<String> response = sendPatch(mockServer, requestBody);

        // then - consumer side stays green; the contract simply records what the SDK emits
        assertThat(response.statusCode()).isEqualTo(204);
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
