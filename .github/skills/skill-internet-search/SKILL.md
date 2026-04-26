---
name: skill-internet-search
description: "Find skills and skill-development resources on the internet for a specific use case. Use when searching online for AI skills, agent skills, Copilot skills, or implementation guides."
argument-hint: "Provide domain, constraints, and expected output format."
user-invocable: true
---

# Skill Internet Search

## When To Use
- You need to find existing skills for a concrete use case.
- You want official guides and practical examples.
- You need a shortlist of candidates before evaluation.

## Inputs
- Skill topic or domain
- Target platform (for example VS Code Copilot, internal agent framework)
- Constraints (license, tooling, language, runtime)

## Procedure
1. Define search intent in one sentence.
2. Search the web with precise query variants:
   - "<topic> skill guide"
   - "<topic> agent skill example"
   - "<platform> SKILL.md"
3. Prioritize sources in this order:
   - Official product documentation
   - Maintained public repositories
   - Community examples with recent activity
4. Collect only evidence-backed facts:
   - Purpose
   - Setup complexity
   - Required tools
   - Last update signal
   - Known limits
5. Produce a normalized candidate list for evaluation.

## Output
- Search scope and filters
- Candidate list with source links
- Evidence summary per candidate
- Open questions before scoring

## Quality Checks
- At least 3 distinct candidates when possible
- At least 1 official documentation source
- No candidate without a source URL
