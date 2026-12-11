package uk.gov.companieshouse.filingresourcehandler.pact;

import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonBody;
import static org.assertj.core.api.Assertions.assertThat;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import uk.gov.companieshouse.api.model.filinggenerator.FilingApi;
import uk.gov.companieshouse.api.model.transaction.Filing;
import uk.gov.companieshouse.filingresourcehandler.factory.FilingFactory;


@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "transaction-api")
class TransactionApiCostContractTest {

    private static final String PROVIDER = "transaction-api";
    private static final String CONSUMER = "filing-resource-handler";
    private static final String PATCH_PATH = "/private/transactions/987654";
    private static final String COMPANY_NUMBER = "12345678";
    private static final String SUBMISSION_ID = "987654-123456-789012";
    private static final String RESOURCE_LINK =
            "/transactions/987654/accounts/87qwerty";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Regression guard for the empty-{@code cost} defect.
     *
     * <p>Previously the consumer sent {@code "cost": ""}, which made {@code Double.parseDouble("")} throw inside
     * transaction-api's {@code isFilingRefundable(..)}. The guard in {@link FilingFactory} now leaves {@code cost} unset, and
     * the SDK's {@code @JsonInclude} drops it, so the key is absent from the wire entirely.
     *
     * <p>The contract below therefore declares a filing with <strong>no {@code cost} key</strong>. Pact matches request bodies
     * strictly, so if the defect is ever reintroduced the extra key fails this test immediately.
     */
    @Pact(consumer = CONSUMER, provider = PROVIDER)
    public V4Pact patchTransactionWithEmptyCost(PactDslWithProvider builder) {
        return builder
                .given("a transaction 987654 exists that can be patched")
                .uponReceiving("a PATCH for a processing filing that omits an empty cost")
                .path(PATCH_PATH)
                .method("PATCH")
                .matchQuery("force", "true", "true")
                .headers("Content-Type", "application/merge-patch+json")
                .body(newJsonBody(body -> {
                    // The real PATCH body is a Transaction whose "filings" map holds the
                    // Filing keyed by submissionId. resources is emptied out.
                    body.object("filings", filings ->
                            filings.object(SUBMISSION_ID, filing -> {
                                filing.stringType("status", "rejected");
                                filing.stringType("type", "accounts");
                                filing.stringType("company_number", COMPANY_NUMBER);
                                filing.stringType("description", "Annual Accounts");
                                filing.stringType("description_identifier", "");
                                filing.object("description_values", values -> {
                                });
                                // NOTE: no "cost" key - the fix means it is never sent
                                filing.object("links", links ->
                                        links.stringType("resource", RESOURCE_LINK));
                                // Fields the SDK Filing always serialises as null.
                                filing.nullValue("date_of_creation");
                                filing.nullValue("processed_at");
                                filing.nullValue("reject_reasons");
                            }));
                    body.object("resources", resources -> {
                    });
                }).build())
                .willRespondWith()
                .status(204)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "patchTransactionWithEmptyCost")
    void consumerSendsEmptyCostWhichBreaksTransactionApi(MockServer mockServer)
            throws Exception {
        // given — a filing whose upstream cost is empty (the real-world trigger)
        FilingApi filingApi = new FilingApi();
        filingApi.setKind("accounts");
        filingApi.setDescription("Annual Accounts");
        filingApi.setCost(""); // empty cost from upstream
        filingApi.setDescriptionValues(new HashMap<>());

        Map<String, String> links = new HashMap<>();
        links.put("resource", RESOURCE_LINK);

        // when — the production FilingFactory builds the filing, which is nested
        // inside the patch body's "filings" map keyed by submissionId (as in prod).
        Filing patchFiling = new FilingFactory().getFiling(filingApi, COMPANY_NUMBER, links);
        Map<String, Object> transactionPatch = Map.of(
                "filings", Map.of(SUBMISSION_ID, patchFiling),
                "resources", Map.of());
        String requestBody = objectMapper.writeValueAsString(transactionPatch);

        HttpResponse<String> response = sendPatch(mockServer, requestBody);

        // then — the mock provider accepted the request, so the shape matches the contract
        assertThat(response.statusCode()).isEqualTo(204);

        // ...and the empty cost never reaches the wire, so transaction-api's
        // Double.parseDouble(..) in isFilingRefundable(..) cannot blow up.
        assertThat(requestBody).doesNotContain("\"cost\"");
    }

    private HttpResponse<String> sendPatch(MockServer mockServer, String body)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(mockServer.getUrl() + PATCH_PATH + "?force=true"))
                .header("Content-Type", "application/merge-patch+json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }
}

