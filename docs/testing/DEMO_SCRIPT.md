# Pact demo script (about 10 minutes)

Read the **Say** lines out loud, run the **Run** commands, and point at what
**Show** describes. You don't need to know anything beyond what's on this page.

---

## Before you start (do this 10 minutes early)

```bash
cd /Users/vkumar/repositories/filing-resource-handler-java
export JAVA_HOME=/Users/vkumar/.sdkman/candidates/java/21.0.1-tem

# 1. Broker is up? Expect: HTTP 200
curl -s -o /dev/null -w "HTTP %{http_code}\n" http://localhost/

# 2. Warm up Maven so the demo runs are fast
mvn -q -Dtest='TransactionApi*ContractTest' test
```

Open http://localhost in a browser tab and leave it there.

---

## Part 0: The story (1 minute, no commands)

**Say:**
> "Our service, filing-resource-handler, sends a PATCH to transaction-api
> whenever a filing is processed. One of the fields is `cost`.
>
> When there was no cost, we sent `"cost": ""` (an empty string) instead of
> leaving the field out. transaction-api then runs `Double.parseDouble("")`
> and crashes with a NumberFormatException. We had to revert the build.
>
> Nothing in our own test suite caught this, because both services' tests pass
> on their own. The break is only *between* them. That's what contract testing
> is for."

---

## Part 1: What Pact does (1 minute, no commands)

**Say:**
> "Pact works in three steps:
> 1. The **consumer** (us) writes down exactly what request it sends. That's
>    the contract.
> 2. Our test runs our real code against a fake server that checks the
>    request matches the contract exactly.
> 3. The contract file goes to the **provider** (transaction-api), which
>    replays it against its real controller to prove it can handle it."

---

## Part 2: Pact catches the `cost` bug (3 minutes)

**Say:**
> "The contract says a filing has **no** `cost` key when the cost is empty.
> First, I'll run it with the old SDK, the version that caused the incident."

**Run:**
```bash
mvn -Dprivate-api-sdk-java.version=6.0.33 -Dtest=TransactionApiCostContractTest test
```

**Show:** the red `BUILD FAILURE` and this line:
```text
Expected a Map with keys [company_number, date_of_creation, ...]
but received one with keys [company_number, cost, date_of_creation, ...]
```

**Say:**
> "Look at the second list. There's an extra `cost` key that the contract
> doesn't allow. That's the empty string that crashed transaction-api. If
> this test had existed, the build would have failed before we deployed."

**Say:**
> "The fix is one annotation in api-sdk-java: `NON_NULL` becomes `NON_EMPTY`,
> so empty strings get dropped too. Now the same test with the fixed SDK:"

**Run:**
```bash
mvn -Dtest=TransactionApiCostContractTest test
```

**Show:** green `BUILD SUCCESS`.

**Say:**
> "Same code, same test. The only change is the SDK annotation."

---

## Part 3: The broker, sharing contracts (2 minutes)

**Say:**
> "The contract is a JSON file. We publish it to a Pact Broker so the
> provider team can pull it."

**Run:**
```bash
mvn pact:publish -Dpact.broker.url=http://localhost -Dpact.projectVersion=1.2.0-demo
```

**Show:** three `Publishing ... OK` lines. Then switch to the browser tab at
http://localhost, refresh, and point at the `filing-resource-handler` ->
`transaction-api` row. Click it to show the contract.

---

## Part 4: The deployment gate (1 minute)

**Say:**
> "Before we deploy, we ask the broker: has the provider confirmed it can
> handle our contract?"

**Run:**
```bash
mvn pact:can-i-deploy -Dpacticipant=filing-resource-handler -Dlatest=true
```

**Show:** `Computer says no` and `BUILD FAILURE`.

**Say:**
> "It says no, because transaction-api hasn't verified this contract yet. In
> CI this blocks the deployment. Once the provider's tests pass and report
> back, the same command says yes."

---

## Part 5 (optional, needs the transaction-api repo): the provider breaks

Only do this part if the `transaction-api` repo is checked out next to this one.

**Say:**
> "Contracts also protect the other direction. This contract has two
> requests that differ by one field: one resource with `links`, one without."

**Run:**
```bash
mvn -Dtest=TransactionApiResourceLinksContractTest test
cp target/pacts/filing-resource-handler-resources-transaction-api.json \
   ../transaction-api/src/test/resources/pacts-broken/
cd ../transaction-api
mvn -Dtest=BrokenControllerProviderPactTest test
```

**Show:** one interaction passes (`with links`) and one fails (`omits links`,
500 instead of 204).

**Say:**
> "Without `links`, transaction-api throws a NullPointerException. Our side is
> green, and the provider finds out in its own build, not in production."

---

## Closing (30 seconds)

**Say:**
> "To sum up: the `cost` incident was a mismatch between two services that each
> passed their own tests. Pact checks the agreement between them. It found the
> bug on the consumer side, it shares the contract through the broker, and
> can-i-deploy stops an unverified change from going out."

---

## If something goes wrong

| Symptom | Fix |
|---|---|
| `release version 21 not supported` | Run the `export JAVA_HOME=...` line again |
| `Failed to fetch the root HAL document` | Broker is down: `docker compose up -d` (port must be `80:9292`) |
| Part 2 step 2 also fails | Check the pom says `unversioned` for `private-api-sdk-java` |
| `can-i-deploy` says **yes** in Part 4 | A verification was already published. Say: "here the provider has already verified, so we're allowed to deploy" |

