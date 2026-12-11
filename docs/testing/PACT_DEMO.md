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
                .uponReceiving("a PATCH for a processing filing that omits an empty cost")
                .path("/private/transactions/987654")
                .method("PATCH")
                .matchQuery("force", "true", "true")
                .headers("Content-Type", "application/merge-patch+json")
                .body(/* filings.{submissionId} = Filing WITHOUT a cost key */)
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

### Live demo: the empty-`cost` bug, before and after the SDK fix

The contract declares a filing with **no `cost` key**. Pact matches request
bodies strictly, so an extra key fails the test. The SDK version is a pom
property, so you can switch between the broken and fixed SDK on the command line
without editing any files.

**Step 1: before the fix (published SDK, `@JsonInclude(NON_NULL)`)**

```bash
mvn -Dprivate-api-sdk-java.version=6.0.33 -Dtest=TransactionApiCostContractTest test
```

Expected: **BUILD FAILURE**

```text
body - $.filings.987654-123456-789012:
  Expected a Map with keys [company_number, date_of_creation, ...]
  but received one with keys [company_number, cost, date_of_creation, ...]
```

Point out the extra `cost` key in the second list. `FilingFactory` sets it to
`""` and `NON_NULL` cannot omit an empty string. That `""` is what crashes
`Double.parseDouble` in transaction-api.

**Step 2: after the fix (local SDK, `@JsonInclude(NON_EMPTY)`)**

```bash
mvn -Dtest=TransactionApiCostContractTest test
```

Expected: **BUILD SUCCESS**. Same production code, same test; the only change
is one annotation in `api-sdk-java`.

**Step 3: show the contract that will be handed to the provider**

```bash
python3 -m json.tool target/pacts/filing-resource-handler-transaction-api.json | grep -n '"cost"' \
  || echo "no cost key in the contract"
```

> Before running this demo, check that `api-sdk-java-unversioned.jar` and
> `private-api-sdk-java-unversioned.jar` are installed in `~/.m2`. The pom must
> also say `<private-api-sdk-java.version>unversioned</private-api-sdk-java.version>`.
> Do not commit that version.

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
mvn pact:can-i-deploy -Dpacticipant=filing-resource-handler -Dlatest=true
```

---

## 5b. Demoing a passing AND a failing verification

`TransactionApiResourceLinksContractTest` publishes **two interactions to the same
pact**, differing by exactly one key. The consumer build is green for both — the
difference only appears when `transaction-api` replays them.

| Interaction | Resource body | Provider result |
|---|---|---|
| `...includes the links object` | `{"kind":"...","links":{"resource":"..."}}` | **204 — PASS** |
| `...omits the links object` | `{"kind":"..."}` | **500 — FAIL** |

Why the second one breaks: the provider's `jsonHasPayableResource(..)` calls
`resource.getLinks().containsKey("costs")`. With no `links` key, `getLinks()`
returns `null`, the NPE is mapped to a 500, and the contract expects 204.

Generate and publish both:

```bash
mvn -Dtest=TransactionApiResourceLinksContractTest test
mvn pact:publish -Dpact.broker.url=http://localhost -Dpact.projectVersion=1.1.0-demo
```

Show the one-key difference:

```bash
python3 -c "
import json
d=json.load(open('target/pacts/filing-resource-handler-resources-transaction-api.json'))
for i in d['interactions']:
    print(i['description'])
    print('   ', json.dumps(i['request']['body']['content']))
"
```

### Provider side (`transaction-api` repo)

Pact folders map to the published consumers like this:

| Folder | Consumer pact | Expected |
|---|---|---|
| `src/test/resources/pacts2` | `filing-resource-handler-java` (GET) | passes |
| `src/test/resources/pacts` | `filing-resource-handler` (filings PATCH, has `links`) | passes |
| `src/test/resources/pacts-broken` | `filing-resource-handler-resources` | 1 pass, 1 fail |

Drop the generated file in and run the provider test — a single run shows both
outcomes side by side:

```bash
cp target/pacts/filing-resource-handler-resources-transaction-api.json \
   ../transaction-api/src/test/resources/pacts-broken/

cd ../transaction-api
mvn -Dtest=BrokenControllerProviderPactTest test
```

Both provider tests reuse the same `@State("a transaction 987654 exists that can
be patched")`, so no extra state setup is needed. That matters: the state is
identical for both interactions, which proves the pass/fail hinges on the
**contract body**, not on provider state or datastore fixtures.

### Showing the deployment gate flip

Before any verification is published:

```bash
mvn pact:can-i-deploy -Dpacticipant=filing-resource-handler-resources -Dlatest=true
# Computer says no \_(ツ)_/
# There is no verified pact between ...
```

After the provider publishes a successful verification, the same command returns
`All required verification results are published and successful` and the build
passes. This is the gate that stops a breaking consumer change reaching
production.

> Note the flag is `-Dlatest=true`. `-DlatestVersion=true` is rejected with
> *"The can-i-deploy task requires -DpacticipantVersion=... or -Dlatest=true"*.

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

  