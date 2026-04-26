---
name: skill-evaluation
description: "Evaluate and compare skills using a consistent scoring rubric. Use when rating candidate skills by relevance, reliability, effort, extensibility, and risk."
argument-hint: "Provide candidates and weighting preferences."
user-invocable: true
---

# Skill Evaluation

## When To Use
- You already have candidate skills and need a ranking.
- You need a transparent decision with criteria and weights.
- You must justify a recommendation to a team.

## Default Rubric
Score each criterion from 1 (weak) to 5 (strong):
- Relevance to use case (weight 30%)
- Source reliability and maintenance (weight 20%)
- Integration effort (weight 20%)
- Extensibility and customization potential (weight 15%)
- Operational risk and lock-in (weight 15%)

## Procedure
1. Confirm evaluation context and constraints.
2. Normalize candidate data into comparable fields.
3. Score each criterion with one evidence sentence.
4. Calculate weighted total score:
   - total = sum(score * weight)
5. Rank candidates by total score.
6. Add recommendation with clear tradeoffs.

## Output
- Assumptions and weighting
- Scoring table with criterion-level evidence
- Ranked recommendation
- Risks and mitigation steps

## Notes
- If evidence is missing, flag confidence as low.
- Do not inflate scores for unknown criteria.
