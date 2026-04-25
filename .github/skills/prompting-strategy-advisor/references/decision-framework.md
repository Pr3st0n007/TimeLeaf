# Prompting Strategy Decision Framework

Reference encoding of Anthropic's *Building Effective Agents* (Dec 2024) framework,
extended with the programmatic-vs-interactive dimension from the Day 3 hackathon curriculum.

---

## The Three Stages

| Stage | Name | When to Use | Complexity | Cost/Latency |
|---|---|---|---|---|
| **1** | Optimized LLM Call | Single, well-defined task; one prompt + 1–2 tools solves it | Very Low | Very Low |
| **2** | Workflows | Multi-step; all steps knowable upfront; use predefined code paths | Low–High | Medium |
| **3** | Autonomous Agent | Open-ended; steps discovered at runtime; LLM drives control flow | Very High | High |

> **Start at Stage 1. Escalate only when the lower stage provably fails.**
> *"Most tasks (80%+) are solved by an optimized LLM call."*

---

## Stage 2 — The Five Workflow Patterns

### Pattern 1: Prompt Chaining

| Attribute | Detail |
|---|---|
| **Structure** | Fixed sequence of LLM calls; each step's output feeds the next |
| **When** | Task has 2–5 known, sequential steps; accuracy matters more than speed |
| **Trade-off** | Higher latency; each step is an isolated failure point |
| **Not when** | Steps are independent (→ Parallelization) or unknown upfront (→ Agent) |
| **GlobalMart example** | Generate DQ report outline → validate columns → produce final markdown |

### Pattern 2: Routing

| Attribute | Detail |
|---|---|
| **Structure** | Classify input → direct to a specialized handler |
| **When** | Different inputs require fundamentally different processing paths |
| **Trade-off** | Classifier accuracy is critical; a wrong route produces a wrong answer |
| **Not when** | All inputs follow the same process |
| **GlobalMart example** | "Churn risk?" → ML model; "Sales trend?" → SQL aggregation |

### Pattern 3: Parallelization

| Attribute | Detail |
|---|---|
| **Structure** | Multiple independent LLM calls run simultaneously; results aggregated |
| **Variants** | **Sectioning**: split one task into parallel sub-tasks; **Voting**: same task, diverse prompts |
| **When** | Steps are independent; speed matters; or multiple perspectives improve quality |
| **Trade-off** | Aggregation logic must be robust; cost scales linearly with parallel calls |
| **Not when** | Steps depend on each other (→ Chaining) |
| **GlobalMart example** | One model writes SQL; another checks for PII — results merged |

### Pattern 4: Orchestrator-Workers

| Attribute | Detail |
|---|---|
| **Structure** | Central LLM dynamically assigns sub-tasks to worker LLMs at runtime |
| **Unlike Pattern 3** | Sub-tasks are determined at runtime, not predefined |
| **When** | Task is complex with dynamic structure; intermediate results determine next steps |
| **Trade-off** | More expensive; harder to debug; orchestrator can make poor task assignments |
| **Not when** | Sub-tasks are known in advance (→ Parallelization is simpler and cheaper) |
| **GlobalMart example** | "Analyze Q3 regional impact" → orchestrator auto-splits by region; each worker queries its region |

### Pattern 5: Evaluator-Optimizer

| Attribute | Detail |
|---|---|
| **Structure** | Generator LLM produces output → Evaluator LLM reviews → refine until criteria met |
| **When** | Measurable quality criteria exist; iterative improvement justifies the extra latency |
| **Trade-off** | Latency compounds with each loop; requires clear, automatable stopping criteria |
| **Not when** | First-pass quality is sufficient; or evaluation criteria cannot be formalized |
| **GlobalMart example** | Generate SQL → evaluator checks schema correctness + cost estimate → refine if too expensive |

---

## Stage 3 — Autonomous Agent

| Attribute | Detail |
|---|---|
| **Structure** | Agent receives task → decides tool calls → executes → observes result → decides next → repeat |
| **When** | Steps cannot be determined upfront; agent must reason about what to do next based on results |
| **Key characteristic** | Control flow is driven by LLM reasoning, not by code |
| **Trade-off** | Highest cost, latency, and unpredictability; requires extensive sandboxed testing |
| **Use sparingly** | If the tool-call sequence is knowable in advance → it is a workflow, not an agent |

### Sub-agents

- Stateless agents invoked by a parent (orchestrator) for specialized sub-tasks
- Map to Pattern 4 (Orchestrator-Workers) or the VS Code Explore sub-agent pattern
- Each sub-agent is itself a Stage 1 or 2 system internally

---

## Interactive vs. Programmatic

| Dimension | Interactive (Chat / Copilot) | Programmatic (Code / Job) |
|---|---|---|
| **Trigger** | Human types a prompt | Schedule, event, API call |
| **Frequency** | Ad-hoc, one-off, manual | Recurring, automated, always-on |
| **Best for** | Exploration, design, one-time builds | Nightly audits, CI/CD, Slack bots |
| **Deployment** | VS Code skills / agents | Databricks Jobs, Model Serving, ChatAgent |
| **Human in loop** | Yes | No (or minimal) |
| **Example** | "Audit this one table now" | "Audit 200 tables every morning at 5 AM" |

> **Rule of thumb**: If you do it more than twice, automate it with a programmatic agent.

---

## Decision Tree (Quick Reference)

```
Is the task a single, well-defined step?
├── YES → Stage 1: Optimized LLM Call
└── NO (multi-step)

    Are all steps knowable upfront?
    ├── NO → Can it be split into specialist workers?
    │        ├── YES → Pattern 4: Orchestrator-Workers
    │        └── NO  → Stage 3: Autonomous Agent
    └── YES (workflow patterns apply)

        Does processing differ fundamentally by input type?
        ├── YES → Pattern 2: Routing
        └── NO

            Are steps independent of each other?
            ├── YES → Pattern 3: Parallelization
            └── NO (sequential)

                Does quality require iterative refinement?
                ├── YES → Pattern 5: Evaluator-Optimizer
                └── NO  → Pattern 1: Prompt Chaining

Is this automated / scheduled / event-driven?
└── YES → Wrap chosen pattern in a Programmatic Agent (Databricks Job / ChatAgent)
```

---

## Complexity Ladder

| Pattern | Complexity | Latency | Cost | Predictability |
|---|---|---|---|---|
| Stage 1: Single prompt | Very Low | Very Low | Very Low | Very High |
| Pattern 1: Prompt Chaining | Low | Low–Medium | Low | High |
| Pattern 2: Routing | Low | Low | Low | High |
| Pattern 3: Parallelization | Medium | Low | Medium | High |
| Pattern 5: Evaluator-Optimizer | Medium | Medium | Medium | High |
| Pattern 4: Orchestrator-Workers | High | Medium | High | Medium |
| Stage 3: Autonomous Agent | Very High | High | Very High | Low |
| + Programmatic wrapper | +Low overhead | Same | +Infra cost | Same |

---

## Interview → Decision Mapping

| Q2 trigger | Q3 steps | Q7 predictable | Q4 deps | Q5 routing | Q6 quality | → Recommendation |
|---|---|---|---|---|---|---|
| one-off | one | — | — | no | one-pass | Stage 1: Optimized LLM Call |
| any | 2–5 | yes | sequential | no | one-pass | Pattern 1: Prompt Chaining |
| any | 2–5 | yes | sequential | yes | — | Pattern 2: Routing |
| any | 2–5 | yes | independent | no | one-pass | Pattern 3: Parallelization |
| any | 2–5 | yes | sequential | no | iterative | Pattern 5: Evaluator-Optimizer |
| any | dynamic | no | mixed | — | — | Pattern 4: Orchestrator-Workers |
| any | dynamic | no | unknown | — | — | Stage 3: Autonomous Agent |
| automated | *any above* | — | — | — | — | + Programmatic wrapper |

---

## Common Pitfalls

| Pitfall | Symptom | Correct action |
|---|---|---|
| Over-engineering | More code than prompt; more tools than tasks | Start at Stage 1, escalate only when it provably fails |
| Confusing workflow with agent | Steps are knowable upfront but building an agent anyway | Implement as a workflow; it will be cheaper and more predictable |
| Autonomy ≠ better | Agent adds cost + latency with no quality gain | Question whether any step is genuinely unpredictable |
| Skipping evaluation | Agents work in demos but fail in production | Allocate as much time to testing as to building |
| Under-specifying routing | Classifier too coarse; wrong handler chosen | Define precise classification criteria; test with edge cases |
| No stopping criteria | Evaluator-optimizer loops forever | Define explicit, automatable stopping conditions before building |

---

## Sources

| Source | Reference |
|---|---|
| Anthropic — Building Effective Agents (Dec 2024) | https://www.anthropic.com/engineering/building-effective-agents |
| Day 3 hackathon — Agentic Stack | [01-agentic-stack.md](../../../../hackathon/ai_productivity/Track-B-Databricks/day3-hackathon/background-knowledge/01-agentic-stack.md) |
| Day 3 hackathon — Programmatic Agents | [07-programmatic-agents.md](../../../../hackathon/ai_productivity/Track-B-Databricks/day3-hackathon/background-knowledge/07-programmatic-agents.md) |
| Day 3 hackathon — Building Agents | [04-building-agents.md](../../../../hackathon/ai_productivity/Track-B-Databricks/day3-hackathon/background-knowledge/04-building-agents.md) |
