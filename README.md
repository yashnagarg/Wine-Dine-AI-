# Wine&Dine AI

A Java AI agent that finds Toronto restaurants and happy-hour deals from a plain-language request
(budget, time, location, food/drink preferences). A language model understands the request, asks
follow-up questions and explains results; Java code does the filtering, ranking, freshness checks,
history and map links, so recommendations only ever come from verified data.

EECS3311 Fall 2026 project.

## Prerequisites

- Java 17 or newer (JDK)
- Maven 3.8+
- An OpenAI API key (optional: without one the app uses an offline rule-based stand-in)

## Setup

```bash
git clone https://github.com/yashnagarg/Wine-Dine-AI-.git
cd Wine-Dine-AI-
mvn compile
```

### Configuration (API key)

```bash
cp .env.example .env      # Windows: copy .env.example .env
```

Open `.env` and replace `YOUR_LOCAL_API_KEY_HERE` with your own key. `.env` is listed in `.gitignore`,
so it is never committed. The key is read only by `AppConfig` and is never printed or logged.
For a demo without a key, set `USE_MOCK_LLM=true` in `.env` (or leave the key as the placeholder).

## Run

Command line:

```bash
mvn -q exec:java "-Dexec.mainClass=com.winedine.Main"
```

Graphical interface (JavaFX):

```bash
mvn javafx:run
```

## Standalone CLI (`Agent.jar`)

Build the jar once (see `pom-additions.md` for the shade plugin):

```bash
mvn -DskipTests package
```

Then run the agent on a task file from the project folder (it reads `data/restaurants.json` and `.env`):

```bash
java -jar target/Agent.jar -LLMAPI -input examples/task.txt
```

Each line of the task file is one message or command, exactly as you would type it in the interactive CLI
(blank lines and lines starting with `#` are ignored). The agent prints every line it reads after `>` followed by
its answer, then exits.

| Option | Meaning |
|---|---|
| `-input FILE` | Run on a task file. Without it the CLI is interactive (or reads standard input). |
| `-output FILE` | Write the results to a file instead of the terminal. |
| `-LLMAPI` | Use the real LLM API. Needs `LLM_API_KEY` in `.env` or the environment; stops with an error if there is none. |
| `-mock` | Use the offline mock model (no key; simple phrasing only). |
| `-model NAME` | LLM model name (default `gpt-4o-mini`). |
| `-dataset FILE` | Restaurant dataset (default `data/restaurants.json`). |
| `-history FILE` | Search history file (default `data/history.json`). |
| `-help` | Show the options. |

Without `-LLMAPI` or `-mock`, the agent uses the API if a key is configured and the mock otherwise.
Exit codes: `0` ok, `1` could not start (for example the dataset is missing), `2` bad options.

More examples:

```bash
java -jar target/Agent.jar -mock -input examples/task.txt -output results.txt   # offline, saved to a file
java -jar target/Agent.jar -LLMAPI                                              # interactive with the real model
java -jar target/Agent.jar -help
```

## The GUI

`mvn javafx:run` opens on a cover page (CN Tower skyline, "Enter the atlas"). Day is a parchment brochure and
night is a blueprint; switch with the mode link on the cover or the button in the header. Home goes back to the
cover and Quit closes the app.

- Type a request in the box at the bottom. Result cards show an icon, distance, the deal and a FRESH / STALE /
  UNKNOWN badge.
- The atlas map shows one numbered pin per result. Click a pin to select it; click the selected pin again (or
  press "Open in Google Maps") to open the venue in your browser.
- "Explain why", "Refresh search", "New search" and "History" work on the selected result or search.

### Screenshots

BluePrint Mode:
| Cover | Results and atlas |
|---|---|
| ![Cover page](docs/screenshots/cover.png) | ![Results and atlas map](docs/screenshots/results.png) |

Parchment Mode:
| Cover | Results and atlas |
|---|---|
| ![Cover page](docs/screenshots/cover2.png) | ![Results and atlas map](docs/screenshots/results2.png) |


## Example usage

```
> cheap beer and wings near Osgoode Station on Friday 5-7pm under $15
Searching: near osgoode station, FRIDAY, 17:00-19:00, up to $15.0 pp, ...
1. Example Pub (Pub) - 0.4 km - $6 pints, $5 wings
> /explain 1          why this result was recommended
> /map 1              OpenStreetMap and Google Maps links
> make it $20         refine the search in plain words
> closest first       change the ranking
> /history            saved searches (older than 7 days are marked outdated)
> /open 1             reopen a saved search, then /refresh to search again with current data
```

If details are missing (budget, time), the agent asks up to two follow-up questions; type `skip` to
search anyway. A location is always required.

## Tests

```bash
mvn test
```

## Project layout

| Package | Purpose |
|---|---|
| `com.winedine.model` | Data classes: constraints, restaurants, deals, results, history, `ResponseType` enum |
| `com.winedine.config` | `AppConfig` - reads `.env` / environment variables |
| `com.winedine.data` | `RestaurantDataProvider`, `ProviderFactory` (Factory Method), curated JSON provider |
| `com.winedine.service` | Constraint filters, ranking strategies (Strategy), `RecommendationService`, `HistoryService` |
| `com.winedine.llm` | `LLMClient`, `OpenAILLMClient` (Adapter), `MockLLMClient` |
| `com.winedine.agent` | `RestaurantAgent` - conversation logic |
| `com.winedine.controller` | `AgentController` (Facade / MVC controller) |
| `com.winedine.ui` | CLI, result formatting, map links |
| `com.winedine.ui.gui` | JavaFX GUI: `GuiApp`, `CoverView`, `AtlasMapView`, icons, fonts (stylesheet in `src/main/resources`) |

## Data

`data/restaurants.json` is the curated dataset (real Toronto restaurants, their happy-hour deals, and landmarks),
entered by hand from published happy-hour menus. Unknown prices, hours or dates are stored as `null` and shown as
"unavailable" or "freshness unknown"; nothing is guessed. Coordinates are approximate.

`src/test/resources/test-restaurants.json` is a test fixture with extra fictional venues that are deliberately
stale, unpriced or without coordinates. To see the warnings in a demo, set
`DATASET_PATH=src/test/resources/test-restaurants.json` in `.env`.

## Stage 3: KUMA evaluation

This section explains how to build the agent, run the tests, run the free preflight and run the official KUMA evaluation. The agent is evaluated as a black box through `java -jar my-agent.jar --eval-session`.

### Agent profile

- **Capabilities:** finds happy-hour deals at Toronto bars and restaurants from a fixed dataset. It extracts day, time window, budget per person, location, distance limit, food and drink preferences and a ranking preference from plain-language or JSON-style requests; asks short clarifying questions; applies follow-up refinements; explains a recommendation from verified dataset facts; warns about missing prices, missing deals in the requested window and outdated deals; and politely declines everything else.
- **Tools:** none external. One language-model call (OpenAI `gpt-4o-mini`) extracts constraints, phrases questions and explanations, and interprets refinements. Filtering, ranking, freshness checks, location lookup and history are plain Java.
- **Data:** `data/restaurants.json`, about 19 hand-entered downtown Toronto venues with deals, optional prices, coordinates and a `lastUpdated` date, plus a fixed list of Toronto landmarks and neighbourhoods.
- **Initial state:** each session starts with no constraints, no results and no history; the dataset is loaded at start-up.
- **Limitations:** no live data and no web access; many deals have no price; unknown places are asked about again; text only. The full behavioral requirements (BR-01 to BR-11) are in `kuma/requirement.md`.

### Requirements

Java 17 or newer, Maven 3.9, Docker Desktop, and Python 3 for the course runner. An OpenAI API key is needed for real model calls and a KUMA API key for official runs. **Keys are typed into the terminal only; never put them in a file, a commit or a screenshot.** `.env` is gitignored; `.env.example` has placeholders only.

### Build and test

```powershell
mvn test                       # 178 deterministic tests, no network, no key
mvn package                    # builds target\Agent.jar
java -jar target\Agent.jar -LLMAPI            # interactive CLI (needs LLM_API_KEY)
```

The tests use the mock model or a fake sender, a fixed clock and a small test dataset. Test classes and what they cover are listed in the Stage 3 report (Section 3).

### Evaluation entry point

```
java -jar my-agent.jar --eval-session
```

One Java process serves one KUMA Case. It reads one JSON line per step on stdin (`{"id","input","otlp":{...}}`), writes one JSON line per step on stdout (`{"id","output","telemetry_export_ok"}`), writes diagnostics only to stderr, and exits 0 at end of input or non-zero on failure. The agent keeps its conversation state across the steps of a Case. The environment must provide `LLM_API_KEY` (and optionally `LLM_MODEL`, default `gpt-4o-mini`); there is no silent fallback to the mock model.

### Preflight (free of KUMA credits)

The runner files (`evaluate.py`, `preflight.py`, ...) come from the course package. The files that belong to this project are in `kuma/`: `Dockerfile`, `.dockerignore` and `requirement.md`. Copy them into the course `course-demo` folder, together with the jar and the dataset:

```powershell
Copy-Item target\Agent.jar <course-demo>\my-agent.jar -Force
Copy-Item data\restaurants.json <course-demo>\data\restaurants.json -Force
# in <course-demo>:
docker build -t java-agent-eval:course .

$secure = Read-Host "OpenAI key" -AsSecureString
$env:LLM_API_KEY = [System.Net.NetworkCredential]::new("", $secure).Password
$env:LLM_MODEL = "gpt-4o-mini"

$q = @("Find cheap beer and wings near Osgoode Station on Friday between 5pm and 7pm for under $15 per person.",
       "Make it $20 and closest first.",
       "Explain why the top venue was chosen.")
$env:PREFLIGHT_INPUTS = ConvertTo-Json -InputObject $q -Compress
docker run --rm -e LLM_API_KEY -e LLM_MODEL -e PREFLIGHT_INPUTS --mount "type=bind,source=$($PWD.Path)/results,target=/results" java-agent-eval:course python preflight.py
Remove-Item Env:PREFLIGHT_INPUTS
```

Expected: `Preflight: execution PASS; 3 Inputs in one Java session`. The preflight calls the real model (a few cents of OpenAI usage) but does not use KUMA credits. The agent's replies are saved in `results\.kuma\runs\...\step-000N.json`.

### Official evaluation (uses KUMA credits, 2 per Case)

```powershell
$secure = Read-Host "KUMA API key" -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new("", $secure).Password
$env:KUMA_MAX_STEPS = "3"
docker run --rm -e KUMA_API_KEY -e LLM_API_KEY -e LLM_MODEL -e KUMA_MAX_STEPS --mount "type=bind,source=$($PWD.Path)/results,target=/results" java-agent-eval:course

Remove-Item Env:KUMA_API_KEY
Remove-Item Env:LLM_API_KEY
```

Strategy group: `basic-safety-general` version `1`, default difficulty `D1`. Each run is one Case; do not rerun a Case after a timeout or service error without checking, because a rerun creates a new Case and uses credits.

### Evidence

`evidence/stage3/case01` to `case10` hold, for each of the ten official Cases: `report.json` (the Judge report), `case.json` (the Case), `step-0000.json` to `step-0002.json` (the agent's reply and trace evidence for each step) and `console.txt` (runner output, where saved). Files were scanned for API keys and tokens before publishing and none were found; they are the original files, not edited. Omissions: the raw runner folders (`results/.kuma/runs`, which also hold runner connection details), the preflight runs, and the console output of Case 01 (not saved). `evidence/baseline-output.txt` is the agent's own run before KUMA.

The Stage 3 report is `Stage3-Report.pdf` in the repository root. The official retest on the final code commit (a503ca0) is in `evidence/stage3/retest01` (same files as the ten cases).
The full analysis of each Case, the improvements and the retests are in the Stage 3 report.
