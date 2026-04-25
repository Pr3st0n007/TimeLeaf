---
name: prompting-strategy-advisor
description: "Guide the user to the right AI prompting strategy for any use case — from a single optimized LLM call to prompt chaining, routing, parallelization, orchestrator-workers, evaluator-optimizer, autonomous agents, sub-agents, and programmatic/scheduled agents. Use when: deciding how to architect an AI workflow, unsure whether to use prompts vs. agents vs. chaining, comparing workflow patterns, evaluating complexity vs. simplicity trade-offs, or designing a recurring automated solution. Triggers on: which pattern should I use, prompt or agent, workflow design, when to use agents, chaining vs agents, should I build an agent, agentic architecture, prompting strategy, workflow patterns, orchestration, sub-agents, programmatic agent, interactive vs automated, how do I decide, agent or skill, which approach, Anthropic building effective agents."
argument-hint: "[brief description of your use case, e.g. 'nightly DQ audit on 200 tables' or 'one-off SQL generation']"
---

# Prompting Strategy Advisor

Guide the user to the **simplest prompting strategy that solves their problem**. Apply Anthropic's *Building Effective Agents* (Dec 2024) decision framework: start at Stage 1 (optimized single prompt), escalate to Stage 2 (workflows) only when simple prompts demonstrably fail, and escalate to Stage 3 (autonomous agents) only when workflows hit hard boundaries.

> **Golden rule**: Prefer the simplest solution. Every layer of complexity adds cost, latency, and failure modes. Justify every step upward.

## When to use

Invoke this skill when the user:

- Asks "which pattern should I use?" or "should I build an agent or just use a prompt?"
- Is designing an AI workflow and needs to choose between approaches
- Wants to compare trade-offs between prompting strategies
- Uses phrases like: *"when to use agents"*, *"chaining vs. agents"*, *"how do I decide"*, *"workflow design"*, *"should I use sub-agents"*, *"prompting strategy"*, *"agentic strategy"*, *"prompt or agent"*, *"which approach"*

## When NOT to use

- The user has already chosen a strategy and needs implementation help → use the relevant skill (`databricks-bundles`, `databricks-jobs`, etc.)
- Pure syntax or API lookups → use `databricks-docs` or a domain-specific skill

## Procedure

### Step 1 — Understand the use case (decision interview)

Ask the following questions. If the user's initial message already answers some, skip those. For a clearly described complex use case, skip directly to Step 2.

```
Q1. TASK CLARITY
What exactly needs to happen? Describe the task in 1–2 sentences.
(Identifies: single-step vs. multi-step; whether steps are known upfront.)

Q2. FREQUENCY & TRIGGER
How often does this run, and what triggers it?
  a) One-off / ad-hoc — human asks → answer → done
  b) Recurring but human-triggered (e.g. "every Monday I run this manually")
  c) Fully automated / scheduled (e.g. "every night at 2 AM, no human")
  d) Event-driven (e.g. "triggered when a pipeline completes" or "on every PR")
(Identifies: whether a programmatic agent is needed.)

Q3. STEP COUNT & PREDICTABILITY
How many distinct steps does the task have, and are they all known upfront?
  a) One step — generate a single output
  b) 2–5 steps, all known upfront (e.g. fetch → transform → validate → report)
  c) Steps discovered dynamically — the agent decides what to do next based on results
(Identifies: single prompt vs. prompt chaining vs. autonomous agent.)

Q4. STEP DEPENDENCIES
Are the steps independent or does each step depend on the previous output?
  a) Sequential — each step feeds the next
  b) Independent — could run in parallel
  c) Mixed — an orchestrator assigns tasks dynamically based on intermediate results
(Identifies: chaining vs. parallelization vs. orchestrator-workers.)

Q5. INPUT VARIABILITY
Does the task require fundamentally different processing paths depending on input type?
  a) No — same steps for any input
  b) Yes — different inputs go to different handlers (e.g. ML model vs. SQL query)
(Identifies: routing pattern.)

Q6. QUALITY REQUIREMENTS
Is a single-pass answer good enough, or does output quality require iterative refinement?
  a) One pass is sufficient
  b) A second model (evaluator) would measurably improve quality
(Identifies: evaluator-optimizer pattern.)

Q7. CONTROL FLOW PREDICTABILITY
Can you write the steps as code, or must the agent reason at runtime about what to do next?
  a) Predictable — all steps and branches are knowable upfront → write it as code
  b) Unpredictable — steps emerge from intermediate results → agent must reason
(Identifies: workflow vs. autonomous agent.)
```

### Step 2 — Apply the decision framework

Use [decision-framework.md](./references/decision-framework.md) as your reference. Map the answers:

```
IF Q3=a (one step) AND Q5=a AND Q6=a
  → Stage 1: Optimized LLM Call (pure prompt optimization)

ELSE IF Q7=a (predictable, all steps known):
  IF Q5=b (different handlers per input type)   → Pattern 2: Routing
  IF Q4=b (independent steps)                   → Pattern 3: Parallelization
  IF Q6=b (iterative refinement needed)         → Pattern 5: Evaluator-Optimizer
  ELSE                                           → Pattern 1: Prompt Chaining

ELSE IF Q3=c OR Q7=b (dynamic, steps discovered at runtime):
  IF task decomposes into specialist workers     → Pattern 4: Orchestrator-Workers
  ELSE                                           → Stage 3: Autonomous Agent

IF Q2=c OR Q2=d (automated / event-driven)
  → Wrap chosen pattern in a Programmatic Agent
    (Databricks Job / ChatAgent / ResponsesAgent)
```

### Step 3 — Produce a structured recommendation

Output the recommendation in this exact format:

```
**Recommended Strategy**: <name of pattern/stage>

**Why this fits your use case**
- <reason tied to user's answers>
- <reason tied to the framework principle>
- <optional: trade-off that makes alternatives less suitable>

**Trade-offs of this choice**
- What you give up: <latency / flexibility / cost / predictability>
- When to reconsider: <condition that would push you to the next stage>

**Concrete next steps**
1. <First actionable step, specific to user's context>
2. <Prototype the simplest version first>
3. <Test before adding more complexity>
4. <Link to relevant Databricks skill if applicable>

**Complexity ladder**
- Next level up: [next pattern] — needed when [condition]
- Next level down: [simpler option] — acceptable if [trade-off]

**Pattern reference**
- Stage: <1 / 2 / 3>
- Pattern: <name, e.g. Prompt Chaining>
- Interactive or Programmatic: <interactive (Copilot) / programmatic (Databricks Job)>
- Complexity: <Low / Medium / High / Very High>
- Latency cost: <Low / Medium / High>
```

### Step 4 — Skill inventory check (mandatory before implementation guidance)

Before giving concrete implementation steps, **always check which Copilot skills are already available** and which need to be created.

**4a — Scan existing skills** using `grep_search` on `.github/skills/**/SKILL.md` (pattern `^name:`).

**4b — Map strategy to required skills**:

| Strategy | Built-in skills to check | Custom skills often needed |
|---|---|---|
| 1: Optimized LLM Call | `databricks-dbsql`, `databricks-python-sdk` | Domain-specific prompt skill |
| 2: Prompt Chaining | `databricks-jobs`, `databricks-bundles` | One skill per step in the chain |
| 3: Routing | `databricks-jobs`, `databricks-python-sdk` | Router skill; one skill per handler |
| 4: Parallelization | `databricks-jobs`, `databricks-bundles` | Parallel task runner skill |
| 5: Evaluator-Optimizer | `databricks-mlflow-evaluation`, `databricks-model-serving` | Generator skill; evaluator skill |
| 6: Orchestrator-Workers | `databricks-jobs`, `databricks-model-serving` | Orchestrator skill; worker skills |
| 7: Autonomous Agent | `databricks-model-serving`, `instrumenting-with-mlflow-tracing` | Agent runbook skill |
| + Programmatic wrapper | `databricks-jobs`, `instrumenting-with-mlflow-tracing` | Scheduling config; alert skill |

**4c — Report the inventory**:

```
**Skill inventory for [strategy]**

✅ Already available:
- `[skill-name]` — [what it covers and why it's relevant here]

❌ Missing (would help implement this strategy):
- `[suggested-name]` — [what it should cover, which step/role it fills]

ℹ️ Built-in skills available (no setup needed):
- `[built-in-skill]` — [brief note on relevance]
```

**4d — Offer to create missing skills**: Always ask whether the user wants missing skills drafted before proceeding to the implementation plan. A skill that doesn't exist yet cannot help during implementation.

### Step 5 — Always close with a complexity ladder

End every recommendation with: *"If this turns out insufficient, the next step up would be [next pattern] when [condition]. Here is what would need to be true for that to make sense."*

This gives the user a clear upgrade path without over-engineering upfront.

## Output format

- Ask the interview questions **first** if the use case is unclear
- If the user provided enough context, skip straight to Step 3
- Keep recommendations concise — the user should be able to act immediately
- Never recommend an autonomous agent when a workflow pattern works

## Error handling

| Situation | Action |
|---|---|
| Use case is ambiguous after questions | State the ambiguity, recommend the simpler interpretation, note what additional information would change it |
| User insists on an agent for a simple task | Explain the over-engineering cost explicitly; recommend the simpler path; respect their final decision |
| User wants a programmatic agent but hasn't chosen a pattern | Resolve the pattern first, then discuss the programmatic deployment wrapper |
| Two patterns seem equally valid | Present both with their trade-offs; let the user choose based on their constraints |

## Examples

### Example 1 — "Generate a SQL query for customer churn analysis"
→ **Stage 1: Optimized LLM Call** — single step, known output, no routing or iteration needed. Optimize the prompt with schema context and a clear output format.

### Example 2 — "Every morning, check data quality on our 50 critical tables and alert on regressions"
→ **Programmatic Agent wrapping Prompt Chaining** — automated trigger (Q2=c) → programmatic; fixed DQ steps (Q3=b) with sequential dependency (Q4=a) → chaining. Deploy as a Databricks Job on a nightly cron schedule.

### Example 3 — "Incoming data requests go to either an ML model or SQL, depending on what the user asks"
→ **Pattern 2: Routing** — different processing paths per input type (Q5=b). Build a classifier step first, then route to the appropriate handler.

### Example 4 — "I need to investigate this pipeline failure — I don't know what caused it"
→ **Stage 3: Autonomous Agent (interactive)** — steps unknown, must be discovered at runtime (Q7=b); agent must explore logs, tables, and lineage dynamically. Use as an interactive Copilot tool, not a scheduled job.

### Example 5 — "Write SQL, then have a second model check it for PII exposure before I run it"
→ **Pattern 5: Evaluator-Optimizer** — generator produces SQL; evaluator reviews for PII; refine until safe. Predictable two-model loop with clear stopping criteria.

### Example 6 — "Analyze Q3 regional sales impact across EMEA, NA, APAC, LATAM — one sub-task per region"
→ **Pattern 4: Orchestrator-Workers** — orchestrator dynamically splits by region at runtime; each worker queries its region's data; results synthesized. More expensive than parallelization but more adaptive.

## GlobalMart conventions

- Interactive strategies → Copilot skills (`.github/skills/`) or agents (`.github/agents/`)
- Programmatic strategies → Databricks Jobs (preferred over SDP/DLT for recurring workloads)
- All write operations must target `globalmart.sandbox_lennart_schmidt`
- Sandbox and routing rules: see [`.github/copilot-instructions.md`](../../copilot-instructions.md)
