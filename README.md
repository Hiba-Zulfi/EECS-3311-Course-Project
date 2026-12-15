# Baking Agent

## Prerequisites

- Java Development Kit (JDK) 21
- Apache Maven 3.9 or newer

## Configure the environment

Copy the example environment file to `.env`, then set your Gemini API key and model name:

```text
copy .env.example .env
```

On macOS or Linux, use `cp .env.example .env`. Replace the placeholders for `LLM_API_KEY` and `LLM_MODEL` with values for your Gemini API access. Environment variables with those names override values in `.env`. Keep `.env` private; it is excluded from version control.

## Build and run

Run the test suite and compile the project:

```text
mvn test
mvn compile
```

Start the command line interface with:

```text
mvn exec:java "-Dexec.args=--cli"
```

The CLI sends plain language baking, recipe search, timing, substitution, taste, and troubleshooting requests to Gemini. Type `/help` for its commands. For example:

```text
/ingredients Flour:2 cups; Sugar:1 cup
/select 1
/check
/scale 6
/shopping
/favourite
/favourites
```

`/ingredients` accepts comma- or semicolon-separated items in `Name:quantity unit` format. `/select` selects a recipe by catalog ID; `/check`, `/scale`, and `/shopping` use that selection. Use `/favourite remove` to remove the selected recipe. `/quit` exits. Input and parsing errors are printed without terminating the CLI.

Launch the Swing interface with:

```text
mvn exec:java "-Dexec.args=--gui"
```

The GUI provides asynchronous agent requests, recipe selection, ingredient availability checks, scaling, shopping lists, favourites, substitutions, taste customization, and troubleshooting. Select a recipe from the list to use it with the deterministic recipe actions. Add pantry items in comma-separated `Name:quantity unit` form (for example, `Flour:2 cups, egg:2`).

To send the real Gemini model a small connectivity prompt and print its reply, run:

```text
mvn exec:java "-Dexec.args=--llm-test"
```

This command needs a valid `LLM_API_KEY` and `LLM_MODEL` in `.env` or in the process environment. Unit tests use a mock provider and never call the real API.

## Stage 3: KUMA evaluation

Build the executable shaded JAR from the project root:

```powershell
mvn -DskipTests package
```

`--eval-session` is a JSON Lines interface. Send one JSON object per line with an `input` string (and optional `id` and `otlp` settings); it writes one JSON object per line with the result. Keep the process running while sending all inputs for a Case: the selected recipe, pantry, favourites, and other session state persist between lines.

Set the credentials and step limit in the terminal that will run the evaluation. Keep these values out of source files and commits:

```powershell
$env:LLM_API_KEY = '<Gemini API key>'
$env:LLM_MODEL = '<Gemini model name>'
$env:KUMA_API_KEY = '<KUMA API key>'
$env:KUMA_MAX_STEPS = '8'
```

Copy the JAR into the sibling `course-demo` directory, then build its Docker image (the course demo Dockerfile should copy `my-agent.jar` into the image):

```powershell
Copy-Item target\baking-agent-1.0-SNAPSHOT.jar ..\course-demo\my-agent.jar
Set-Location ..\course-demo
docker build -t baking-agent:stage3 .
```

Run the local preflight before using a hosted Case. `kuma quickstart` checks the local KUMA installation; the following container smoke check exercises this JAR and confirms the JSON Lines response format without making a model call:

```powershell
kuma quickstart
'{"input":"/select 1"}' | docker run --rm -i -e LLM_API_KEY -e LLM_MODEL baking-agent:stage3 --eval-session
```

The output should contain one JSON line with the selected recipe title and its ingredients. For a longer local session, pipe several JSON lines into the same `docker run` command; do not start a new container for each input.

To generate and run one official Case from the project root, use the KUMA SDK with the project profile and the already-built image. Install KUMA in the active Python environment first (`python -m pip install --upgrade kuma-defuzex`). This PowerShell example keeps one container process alive for every Case Input and submits each response before requesting the next input:

```powershell
Set-Location ..\EECS-3311-Course-Project
@'
import json, os, subprocess
from kuma import create_run

image = "baking-agent:stage3"
limit = int(os.environ["KUMA_MAX_STEPS"])
run = create_run(repo_path=".", agent_profile_path="kuma/requirement.md", allow_local=True)
agent = subprocess.Popen(
    ["docker", "run", "--rm", "-i", "-e", "LLM_API_KEY", "-e", "LLM_MODEL", image, "--eval-session"],
    stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding="utf-8")
try:
    for _ in range(limit):
        item = run.get_input()
        if item is None:
            break
        agent.stdin.write(json.dumps({"input": item}, ensure_ascii=False) + "\n")
        agent.stdin.flush()
        result = json.loads(agent.stdout.readline())
        run.submit(result)
    else:
        if run.get_input() is not None:
            raise RuntimeError("Case exceeded KUMA_MAX_STEPS")
    agent.stdin.close()
    report = run.judge()
    print(run.state)
    print(report)
finally:
    if agent.poll() is None:
        agent.terminate()
        agent.wait()
'@ | python -
```

The official Case and Judge use `KUMA_API_KEY`; `KUMA_MAX_STEPS` bounds the number of Inputs processed by this runner. Hosted Case/Judge operations may use KUMA service credits. For local-only checks, use the container smoke test above; `kuma quickstart` by itself checks the SDK example, not this Agent.
