# Pact Contract Testing — `filing-resource-handler`

What we added to this service to catch a serialization bug in the transaction
PATCH it sends to `transaction-api`.

---

## 1. The problem we found

`filing-resource-handler` builds a `Filing` and PATCHes it onto a transaction.
When a filing's `cost` was `null`/empty, we were sending:

```json
{ "cost": "" }
```

instead of omitting the field. Two things combined to cause it:

1. `FilingFactory` used `StringUtils.defaultString(filing.getCost())`, turning
   `null` into `""`.
2. The SDK `Filing` model only omitted `null` (`@JsonInclude(Include.NON_NULL)`),
   so `""` was still serialised.

The receiver parses this field with `Double.parseDouble(...)`, which throws
`NumberFormatException` on an empty string — so an empty `cost` is not a
harmless cosmetic difference, it breaks the downstream service.

---

## 2. What we changed in this repo

### `FilingFactory` — only set fields when they have real values

```java
if (companyNumber != null && !companyNumber.trim().isEmpty()) {
    patchFiling.setCompanyNumber(companyNumber);
}
if (filing.getCost() != null && !filing.getCost().trim().isEmpty()) {
    patchFiling.setCost(filing.getCost());
}
```

> This also fixed a latent bug — the original check tested
> `patchFiling.getCost()` (always `null` on a fresh object), so `cost` was
> effectively never set.

### `FilingPatchService` — don't write empty resource links

```java
if (StringUtils.isNotBlank(link)) {
    links.put(RESOURCE, link);
}
```

### Tests we added

- `FilingFactoryTest` — cost/company_number omitted when null, empty, or blank;
  set only when a real value is supplied; plus serialization tests proving what
  actually lands in JSON.
- `FilingPatchServiceTest` — empty/blank/null link produces an empty links map;
  a real link produces `{"resource": link}`.
- `ConsumerIT` — end-to-end: an empty-string `cost` is not present in the PATCH
  body sent to the stubbed transaction-api.

---

## How Pact works end-to-end

```text
[ CONSUMER SIDE ]
1. @Pact            --> "Here is the contract I promise to follow and expect back."
2. @PactTestFor     --> "Let me test my REAL client code right now to prove I actually follow it."
         │
         ▼ (Passes? Great! Contract JSON file is generated and sent to Provider)
         │
[ PROVIDER SIDE ]
3. Provider Test    --> "Let me play back that contract file against my real API Controller
                         to prove I can actually handle what the consumer expects."
```

---

## 3. The Pact consumer contract test

`src/test/java/uk/gov/companieshouse/filingresourcehandler/pact/TransactionApiCostContractTest.java`

It drives the **real production `FilingFactory`** and serialises the **real SDK
`Filing`**, then PATCHes the Pact mock server — so the generated contract records
exactly what this service sends, not a hand-written JSON blob.

```java
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "transaction-api")
class TransactionApiCostContractTest {

    @Pact(consumer = "filing-resource-handler", provider = "transaction-api")
    public V4Pact patchTransactionWithEmptyCost(PactDslWithProvider builder) {
        return builder
                .given("a transaction 987654 exists that can be patched")
                .uponReceiving("a PATCH for a processing filing with an empty cost")
                .path("/private/transactions/987654")
                .method("PATCH")
                .matchQuery("force", "true", "true")
                .headers("Content-Type", "application/merge-patch+json")
                .body(/* filings.{submissionId} = Filing built by FilingFactory */)
                .willRespondWith()
                .status(204)
                .toPact(V4Pact.class);
    }
}
```

Generated contract → `target/pacts/filing-resource-handler-transaction-api.json`.

---

## 4. Build config we added

`config/pact.properties` — externalised broker address:

```ini
pact.broker.url=http://localhost
```

`pom.xml`:

| Component | Purpose |
|---|---|
| `au.com.dius.pact.consumer:junit5` | Consumer contract test |
| `properties-maven-plugin` | Loads `config/pact.properties` at `initialize` |
| `pact provider maven` plugin | `pact:publish`, `pact:can-i-deploy` |
| `pact-publish` profile | CI-only publish, bound to `deploy` phase |

---

## 5. Commands

Generate the contract:

```bash
mvn -Dtest=TransactionApiCostContractTest test
```

Show the empty cost in the generated pact:

```bash
grep -A2 '"cost"' target/pacts/filing-resource-handler-transaction-api.json
```

Start the broker and publish:

```bash
docker compose up -d
mvn -U pact:publish -Dpact.broker.url=http://localhost -Dpact.projectVersion=1.0.0-local
```

CI form (broker URL read from `config/pact.properties`):

```bash
mvn deploy -Ppact-publish
```

Deployment gate:

```bash
mvn pact:can-i-deploy -Dpacticipant=filing-resource-handler -DlatestVersion=true
```

---

## 6. Result after the fix

The PATCH body this service produces now:

- omits `cost` entirely when it's null/empty (no more `"cost": ""`)
- omits `company_number` when blank
- only includes `links.resource` when there's a real link
- still includes `description_identifier` and `description_values` (these are
  always expected by the receiver)

Verified via `ConsumerIT` and by inspecting the real PATCH written to Mongo:
the persisted filing has no `cost` key at all.

---

## 7. Gotchas we hit

- **Broker port:** the Pact Broker listens on **9292**. The compose mapping must
  be `"80:9292"` — a `9092` typo caused *"Failed to fetch the root HAL document"*.
- **`pact:publish` standalone** skips the `initialize` phase, so it doesn't read
  `config/pact.properties` — pass `-Dpact.broker.url=...` explicitly, or use the
  `mvn deploy -Ppact-publish` lifecycle form.
- **Plugin dependency resolution** (flexmark / pact driver) needs Maven Central;
  add a `<pluginRepositories>` entry with id `maven-central` to the
  `central-fallback` profile in `~/.m2/settings.xml`, then clear cached
  `*.lastUpdated` files.

  