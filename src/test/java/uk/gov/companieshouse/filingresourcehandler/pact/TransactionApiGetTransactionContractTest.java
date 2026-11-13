package uk.gov.companieshouse.filingresourcehandler.pact;
import static org.assertj.core.api.Assertions.assertThat;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import uk.gov.companieshouse.api.InternalApiClient;
import uk.gov.companieshouse.api.http.ApiKeyHttpClient;
import uk.gov.companieshouse.api.model.transaction.Resource;
import uk.gov.companieshouse.api.model.transaction.SubmittedBy;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.filingresourcehandler.apiclient.ResponseHandler;
import uk.gov.companieshouse.filingresourcehandler.apiclient.TransactionsApiClient;

/**
 * Contract for the GET that filing-resource-handler-java makes when it receives a transaction-closed
 * message.
 *
 * <p>The expected RESPONSE body is not hand-written: it is serialised from the api-sdk-java
 * {@link Transaction} model, so the published pact always describes the shape the SDK expects to
 * deserialise. The consumer test therefore stays green whatever the SDK does - rename a field and
 * both the expectation and the deserialisation move together.
 *
 * <p>The break surfaces during provider verification. Pact compares the expected response body
 * against what transaction-api actually returns, so if the SDK starts expecting
 * {@code resource_kind} while the provider still emits {@code kind}, verification fails with a
 * named missing field. Nothing in this repository's build notices.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = TransactionApiGetTransactionContractTest.PROVIDER)
class TransactionApiGetTransactionContractTest {

    static final String PROVIDER = "transaction-api";
    static final String CONSUMER = "filing-resource-handler-java";

    private static final String TRANSACTION_ID = "987654";
    private static final String TRANSACTION_URL = "/transactions/" + TRANSACTION_ID;
    private static final String GET_PATH = "/private" + TRANSACTION_URL;

    private static final String RESOURCE_ID = "87qwerty";
    private static final String KIND = "accounts";
    private static final String FILING_MODE = "accounts";
    private static final String COMPANY_NAME = "TEST COMPANY LIMITED";
    private static final String COMPANY_NUMBER = "12345678";
    private static final String APPLICATION_ID = "test-oauth2-client-id";

    private static final ObjectMapper SDK_MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * The transaction the consumer needs back, expressed through the SDK model. Only the fields
     * the consumer actually reads are populated - NON_NULL inclusion keeps everything else out of
     * the contract, so the provider is not pinned to fields we do not care about.
     */
    private static Transaction expectedTransaction() {
        Resource resource = new Resource();
        resource.setKind(KIND);
        resource.setLinks(Map.of("resource", TRANSACTION_URL + "/accounts/" + RESOURCE_ID));

        Transaction transaction = new Transaction();
        transaction.setId(TRANSACTION_ID);
        transaction.setCompanyName(COMPANY_NAME);
        transaction.setCompanyNumber(COMPANY_NUMBER);
        transaction.setFilingMode(FILING_MODE);
        transaction.setResources(Map.of(RESOURCE_ID, resource));

        // FilingReceivedFactory reads every one of these to build the presenter record.
        transaction.setClosedBy(Map.of(
                "forename", "Jane",
                "surname", "Smith",
                "language", "en",
                "id", "user-123"));

        SubmittedBy submittedBy = new SubmittedBy();
        submittedBy.setApplicationId(APPLICATION_ID);
        transaction.setSubmittedBy(submittedBy);

        return transaction;
    }

    @Pact(consumer = CONSUMER, provider = PROVIDER)
    public V4Pact getClosedTransaction(PactDslWithProvider builder) throws Exception {
        String body = SDK_MAPPER.writeValueAsString(expectedTransaction());

        return builder
                .given("a closed transaction 987654 exists with an accounts resource")
                .uponReceiving("a GET for a closed transaction")
                .path(GET_PATH)
                .method("GET")
                .willRespondWith()
                .status(200)
                // Exact body, generated from the SDK model and with no type matchers: the provider
                // must return precisely these field names when the interaction is replayed.
                .body(body, "application/json")
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "getClosedTransaction")
    void consumerReadsClosedTransaction(MockServer mockServer) {
        TransactionsApiClient client = new TransactionsApiClient(
                () -> internalApiClient(mockServer.getUrl()), new ResponseHandler());

        Optional<Transaction> result = client.getTransaction(TRANSACTION_URL);

        // Assert on the fields the consumer depends on downstream. These go straight into the
        // filing-received Kafka message, and FilingReceivedFactory defaults missing values to ""
        // rather than failing - which is exactly why the contract has to police them.
        assertThat(result).isPresent();
        Transaction transaction = result.get();
        assertThat(transaction.getId()).isEqualTo(TRANSACTION_ID);
        assertThat(transaction.getCompanyName()).isEqualTo(COMPANY_NAME);
        assertThat(transaction.getCompanyNumber()).isEqualTo(COMPANY_NUMBER);
        assertThat(transaction.getFilingMode()).isEqualTo(FILING_MODE);
        assertThat(transaction.getClosedBy()).containsEntry("forename", "Jane");
        assertThat(transaction.getSubmittedBy().getApplicationId()).isEqualTo(APPLICATION_ID);
        assertThat(transaction.getResources().get(RESOURCE_ID).getKind()).isEqualTo(KIND);
    }

    private InternalApiClient internalApiClient(String baseUrl) {
        InternalApiClient client = new InternalApiClient(new ApiKeyHttpClient("pact-test-key"));
        client.setBasePath(baseUrl);
        client.setInternalBasePath(baseUrl);
        return client;
    }
}