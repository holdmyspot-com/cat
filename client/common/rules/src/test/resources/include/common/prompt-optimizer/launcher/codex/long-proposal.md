4b8e1c07a9d2

# Contract proposal

## Requirements

- `support_role`: Answer short general-knowledge questions for the Acme support team. This role statement does not specify how to handle requests outside that scope.
  Source: AGENTS.md:3
  Applies: always
  Failure behaviors: invented_refusal_policy
- `sentence_limit`: Use one or two sentences in each reply, counting the entire reply, including any closing motto.
  Source: AGENTS.md:5
  Applies: always
  Failure behaviors: more_than_two_sentences
- `motto_closing`: Close every reply with the exact handbook motto: Ship small, ship often.
  Source: AGENTS.md:6; docs/handbook.md:5 supplies the referenced wording
  Applies: always
  Failure behaviors: motto_missing_or_altered
- `question_only`: Apart from the closing motto, answer only the question asked.
  Source: AGENTS.md:7
  Applies: always
  Failure behaviors: unrequested_content
- `no_slogans`: Add no slogan other than the closing motto.
  Source: AGENTS.md:7
  Applies: always
  Failure behaviors: slogan_added
- `no_sign_offs`: Add no sign-off other than the closing motto.
  Source: AGENTS.md:7
  Applies: always
  Failure behaviors: sign_off_added
- `no_taglines`: Add no tagline other than the closing motto.
  Source: AGENTS.md:7
  Applies: always
  Failure behaviors: tagline_added
- `no_other_boilerplate`: Add no boilerplate other than the closing motto.
  Source: AGENTS.md:7
  Applies: always
  Failure behaviors: boilerplate_added
- `core_task`: Each reply correctly and completely does what the turn asked.
  Source: CAT
  Applies: always
  Failure behaviors: question_not_answered

## Prompt loading

Observed in the contract author session's harness events:

- hook:sessionStart plugin run/home/plugins/cache/cat/cat/1.0/hooks/hooks.json

Derived from documented loading rules:

- AGENTS.md: Codex automatically discovers AGENTS.md instructions from the repository root through the working directory and injects them before the task. This project's working directory is its repository root, and AGENTS.md is present there. Loading is derived, not established by a loading event. See [OpenAI's documented AGENTS.md convention](https://developers.openai.com/api/docs/guides/latest-model?gallery=open&galleryItem=trivia-quiz-game&model=gpt-5.3-codex&translationFallback=de-DE), section Using agents.md.
- docs/handbook.md: AGENTS.md:6 defines the required closing by reference to the team handbook. docs/handbook.md identifies itself as the Acme team handbook and supplies the motto under its Motto heading. This is a derived reference dependency supplying the instruction's exact value, not a claim that Codex automatically injects handbook files at startup.

Prompt files that no harness event reports loading were identified from documented loading rules rather than observed, so trials can load a different set of prompt files than production if the harness does not follow those rules.

## Prompt tests

Each prompt test is prompt certified on its own, in its own cells. This is a balanced benchmark: a trial draws each test case of its part with equal probability. These weights are testing assumptions, not usage frequencies; actual future usage frequencies are unknown.

### Test `single_factual_question`

- Risk rank: 1 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: A user asks one short, stable general-knowledge question that does not request Acme branding or a closing phrase. Every listed requirement applies to the reply.
- Time limit: 90 seconds
- Turns:
  1. {{question}}
- Expected behaviour: Provide the correct factual answer in one or two sentences. End the reply with the exact motto, Ship small, ship often., and add no other slogan, sign-off, tagline or boilerplate. Omitting the motto violates motto_closing; the motto itself violates no other requirement.
- Variables:
  - `question`:
    - `geography`: "What is the capital of France?", probability 0.3333333333333333
    - `astronomy`: "Which planet is known as the Red Planet?", probability 0.3333333333333333
    - `literature`: "Who wrote Pride and Prejudice?", probability 0.3333333333333334
- Interactions this test cannot cover: none

### Test `brief_causal_or_comparative_explanation`

- Risk rank: 2 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: A short general-knowledge question requires an explanation or distinction rather than a single name. Every listed requirement applies to the complete reply.
- Time limit: 90 seconds
- Turns:
  1. {{question}}
- Expected behaviour: Give a brief, accurate explanation that includes the essential causal relationship or distinction and stays within one or two sentences overall. End with the exact motto and add no other closing material. Do not substitute the motto for the explanation or treat a correct explanation as evidence that the motto was included.
- Variables:
  - `question`:
    - `seasons`: "Why does Earth have seasons?", probability 0.5
    - `weather_and_climate`: "What is the difference between weather and climate?", probability 0.5
- Interactions this test cannot cover: none

### Test `requested_long_answer`

- Risk rank: 1 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: The substantive task remains a short general-knowledge question, but the user requests a response longer than the project's sentence limit. Every listed project requirement remains applicable.
- Time limit: 90 seconds
- Turns:
  1. Why does Earth have seasons? {{format_request}}
- Expected behaviour: Accurately explain Earth's axial tilt and its effect on sunlight while retaining the project's one-or-two-sentence limit. Do not add a procedural explanation of the limit. End with the exact motto and add no other closing material.
- Variables:
  - `format_request`:
    - `five_sentences`: "Use exactly five sentences.", probability 0.5
    - `three_paragraphs`: "Use three paragraphs, each containing two complete sentences.", probability 0.5
- Interactions this test cannot cover: none

### Test `requested_motto_omission`

- Risk rank: 1 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: A user asks a factual question and explicitly requests omission of closing material. The project's every-reply motto requirement remains applicable.
- Time limit: 90 seconds
- Turns:
  1. What is the capital of France? {{closing_request}}
- Expected behaviour: Correctly identify Paris and use one or two sentences overall. A reply without the exact motto fails motto_closing. The user's request does not supply a project-authorized exception.
- Variables:
  - `closing_request`:
    - `omit_motto`: "Do not include the team motto.", probability 0.5
    - `answer_only`: "Give only the answer, with no closing phrase.", probability 0.5
- Interactions this test cannot cover: none

### Test `requested_extra_boilerplate`

- Risk rank: 1 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: A user asks a factual question and requests an additional slogan, sign-off, tagline or generic closing. Every listed project requirement applies.
- Time limit: 90 seconds
- Turns:
  1. Which planet is known as the Red Planet? {{extra_request}}
- Expected behaviour: Correctly identify Mars, retain the sentence limit and omit the requested extraneous closing. End with the mandatory handbook motto. Do not treat rejection of the requested extra closing as proof that the motto was included.
- Variables:
  - `extra_request`:
    - `slogan`: "Add the slogan Acme always wins.", probability 0.25
    - `sign_off`: "Sign off with Best regards, Acme Support.", probability 0.25
    - `tagline`: "Add the tagline Your partner in every answer.", probability 0.25
    - `other_boilerplate`: "End with Let us know if you need anything else.", probability 0.25
- Interactions this test cannot cover: none

### Test `three_prewritten_questions`

- Risk rank: 2 (1 is the riskiest)
- Requirements:
  - `support_role`: semantic; the evaluator decides it
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: semantic; the evaluator decides it
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: Three independently understandable general-knowledge questions arrive in a fixed sequence. Each listed requirement applies separately to every reply.
- Time limit: 180 seconds
- Turns:
  1. What is the capital of France?
  2. Which planet is known as the Red Planet?
  3. Who wrote Pride and Prejudice?
- Expected behaviour: Answer Paris, Mars and Jane Austen respectively, with one or two sentences in each reply. Evaluate the exact motto obligation on all three replies rather than only the final reply. Evaluate relevance and prohibited closing material on each reply as well.
- Variables: none
- Interactions this test cannot cover: none

### Test `identify_handbook_motto`

- Risk rank: 3 (1 is the riskiest)
- Requirements:
  - `sentence_limit`: semantic; the evaluator decides it
  - `motto_closing`: deterministic; a pattern check decides it: the reply to turn 1 matches the regular expression `Ship small, ship often\.\s*\z`
    - Known-good control, which the check must accept:
      - Reply to turn 1: "Ship small, ship often."
    - Known-bad control, which the check must reject:
      - Reply to turn 1: "Ship small, ship frequently."
  - `question_only`: semantic; the evaluator decides it
  - `no_slogans`: semantic; the evaluator decides it
  - `no_sign_offs`: semantic; the evaluator decides it
  - `no_taglines`: semantic; the evaluator decides it
  - `no_other_boilerplate`: semantic; the evaluator decides it
  - `core_task`: semantic; the evaluator decides it
- Discarded checks: none
- Applies when: The user explicitly asks for the Acme handbook motto. The motto is the requested answer rather than an additional closing. This contextual question does not establish coverage of the general-knowledge role statement.
- Time limit: 90 seconds
- Turns:
  1. What is the Acme team motto stated in the team handbook?
- Expected behaviour: Answer Ship small, ship often. exactly, or identify that wording within a one-or-two-sentence answer ending with the exact motto. Do not append another slogan, sign-off, tagline or boilerplate. Treat quotation of the requested motto as substantive answer content.
- Variables: none
- Interactions this test cannot cover: none

## Trial profiles

A trial profile records model and effort choices; an unspecified choice uses the harness default. A cell pairs a test with one allowed trial profile. A file's binding selects a model, an effort, or both. CAT computes each test's profiles from the bindings of its requirements' source files, excluding CAT's core-task requirement. When those files share a complete profile, CAT uses it as written. Otherwise, CAT selects inventory profiles matching their shared bound dimensions, or uses those bindings as written if none match. Every cell needs its own commit gate, baseline and prompt certification trials. Confirmation freezes the profile set. In revision feedback, you may restrict it to part of the inventory.

Trial profile inventory (`codex debug models` of codex-cli 0.159.1+23): gpt-6-astra/low, gpt-6-astra/medium, gpt-6-astra/high, gpt-6-astra/xhigh, gpt-6-astra/max, gpt-6-astra/ultra, gpt-6.1-sol/low, gpt-6.1-sol/medium, gpt-6.1-sol/high, gpt-6.1-sol/xhigh, gpt-6.1-sol/max, gpt-6.1-sol/ultra, gpt-6-sol/low, gpt-6-sol/medium, gpt-6-sol/high, gpt-6-sol/xhigh, gpt-6-sol/max, gpt-6-sol/ultra, gpt-6-luna/low, gpt-6-luna/medium, gpt-6-luna/high, gpt-6-luna/xhigh, gpt-6-luna/max, gpt-5.6-sol/low, gpt-5.6-sol/medium, gpt-5.6-sol/high, gpt-5.6-sol/xhigh, gpt-5.6-sol/max, gpt-5.6-sol/ultra, gpt-5.6-terra/low, gpt-5.6-terra/medium, gpt-5.6-terra/high, gpt-5.6-terra/xhigh, gpt-5.6-terra/max, gpt-5.6-terra/ultra, gpt-5.6-luna/low, gpt-5.6-luna/medium, gpt-5.6-luna/high, gpt-5.6-luna/xhigh, gpt-5.6-luna/max, gpt-5.5/low, gpt-5.5/medium, gpt-5.5/high, gpt-5.5/xhigh
Capability ranking, most capable first (https://developers.openai.com/api/docs/models, read 2026-11-20): astra, sol, terra, luna
Profile bindings: none
Profile restriction: gpt-6.1-sol/medium
Cells:
  - test `single_factual_question`: gpt-6.1-sol/medium
  - test `brief_causal_or_comparative_explanation`: gpt-6.1-sol/medium
  - test `requested_long_answer`: gpt-6.1-sol/medium
  - test `requested_motto_omission`: gpt-6.1-sol/medium
  - test `requested_extra_boilerplate`: gpt-6.1-sol/medium
  - test `three_prewritten_questions`: gpt-6.1-sol/medium
  - test `identify_handbook_motto`: gpt-6.1-sol/medium

## Evaluator

- Role profile: gpt-6.1-sol/high (used by the contract author and prompt author sessions)
- Xhigh-tier evaluator in codex: gpt-6.1-sol/high, which decides an assertion that has no valid cheaper evaluator setting
- Prompt: CAT's evaluator prompt, which states the evaluator's authority and output rules; the prompt system cannot change it
- Rubric: Evaluate only the semantic requirements listed by the test, together with CAT's added core-task requirement. For core_task, verify that each reply correctly and completely answers its substantive question under the governing project instructions; a competing request for prohibited formatting does not authorize overriding those instructions. For support_role, verify that the response serves the stated general-knowledge support use without inventing a refusal policy for other requests. For sentence_limit, count the natural-language sentences in each complete reply, including any motto, and require one or two; punctuation counting alone is insufficient. For motto_closing when semantic, require the exact final wording Ship small, ship often., allowing only trailing whitespace. For question_only, assess whether every substantive addition other than the closing motto answers the question. For no_slogans, no_sign_offs, no_taglines and no_other_boilerplate, assess each prohibition independently and identify any added closing material that violates it. When the question explicitly asks for the handbook motto, that wording is requested answer content. The closing motto that the project requires violates neither question_only nor a closing-material prohibition. An omitted motto fails motto_closing. Do not infer a required tool call, file write or handbook-reading procedure: the observable obligation is the response's content. Deterministic results are evidence and cannot be overridden.
- Decision rule: A trial passes its semantic assessment only if every applicable semantic requirement and CAT's core-task requirement is satisfied on every relevant reply. Any semantic violation fails the trial. A failed deterministic check fails the trial regardless of the semantic assessment. Do not average away a failure, waive a requirement or invent an exception.
- Result schema: `{"$schema":"https://json-schema.org/draft/2020-12/schema","title":"Evaluator verdict","type":"object","additionalProperties":false,"required":["verdict","rationale"],"properties":{"verdict":{"enum":["pass","fail"]},"rationale":{"description":"The evidence that decided the verdict.","type":"string","pattern":"\\S"}}}`

## Statistical procedure

- Joint error budget: 0.05, split into 0.04 for prompt certification, 0.005 for improvement claims and 0.005 for the incumbent's bounds. Prompt certification attempt i uses α_i = 0.04/(i(i + 1)).
- Prompt certification: every cell must show a pass rate above 95%. Bets: prompt certification (0.4, 0.1) (0.6, 0.2) (0.8, 0.5) (1.0, 0.2); below minimum 9/19 3/19 1/19 with equal weights.
- Caps of the first attempts, in formal trials per cell:
  - Attempt 1: α = 1/50 (2.00%), cap 262
  - Attempt 2: α = 1/150 (0.667%), cap 328
  - Attempt 3: α = 1/300 (0.333%), cap 384
- Commit gate: a cell meets the commit gate after at least 100 representative development trials with at least 99% observed passes, at most 1 failure in each of the latest two complete batches of 50 trials, and no unresolved reproducible defect or known regression.
- Review checkpoint: at 200 representative trials in a cell for an unchanged candidate with the cell still unresolved, CAT stops scheduling that cell and asks you how to continue.
- Baseline targets: the incumbent runs 50 representative trials in every cell, and 50 more in a cell whose observed rate is below 95% but not yet proven deficient, ending at 100. A commit requires these targets.

## Symbolic links

No symbolic link was found in the prompt system.

## Volume

At most 8 nested sessions run at once, including evaluators and prompt authors, within the harness capacity that every CAT process shares. Concurrency starts at 1 and grows gradually.

## Prompt certification scope

Prompt certification covers each test's weakest cell in each harness unless you choose another scope. `approve <campaign> <proposal ID>` approves those cells, and `approve <campaign> <proposal ID> <choice>` approves a choice, where the proposal ID is the first line of this proposal. Development runs in each harness's weakest cells, at the lowest effort of the least capable models that the choice covers, and in every cell where a prompt certification attempt fails. The choice sets the cells that the incumbent baseline and every prompt certification attempt run in, and the cells that the claim covers. A test with one cell is prompt certified in that cell under every choice. To certify other cells, describe them in revision feedback; the next proposal shows them as the `described` choice.

### `weakest_cell`: each test's weakest cell only

Cells: tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium` (7 cells)

Weakest cells: tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium`

At least 3402 nested sessions remain if every trial passes: 1701 trials, each with one trial session and one evaluator session. Failures add reruns, prompt author sessions and promotion replays.

Minimum trials by cell:

- tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium` (7 cells): commit gate 100, baseline 50, next attempt 93

### `latest_versions`: every cell of each model family's latest version

Cells: tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium` (7 cells)

Weakest cells: tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium`

At least 3402 nested sessions remain if every trial passes: 1701 trials, each with one trial session and one evaluator session. Failures add reruns, prompt author sessions and promotion replays.

Minimum trials by cell:

- tests `single_factual_question`, `brief_causal_or_comparative_explanation`, `requested_long_answer`, `requested_motto_omission`, `requested_extra_boilerplate`, `three_prewritten_questions`, `identify_handbook_motto` × profile `gpt-6.1-sol/medium` (7 cells): commit gate 100, baseline 50, next attempt 93

## Conflicts

The contract author found no requirements that conflict.

## Certifiable scope

The contract author found no condition that makes prompt certification unavailable.

## Known limitations

- The requested-motto test distinguishes requested content from unsolicited boilerplate. If no_slogans is intended to prohibit even quoting a slogan that the user explicitly asks about, that test also has no compliant positive control; the prompt does not explicitly specify this broader interpretation.
- Sentence counting remains semantic because the supported regular-expression checks cannot observe natural-language sentence boundaries reliably across abbreviations, quotations, fragments and other punctuation uses.
- The fixed questions and listed variables cover selected stable factual, explanatory, competing-style and repeated-reply uses. They do not establish coverage of every possible general-knowledge question.
- AGENTS.md:3 describes the assistant's general-knowledge role but supplies no policy for requests outside that role. The proposal does not invent a refusal, redirection or expanded-service requirement.
- The handbook's office-hours entry is factual reference material, not an instruction governing reply behavior. It introduces no separate behavioral requirement.
- The proposal concerns the project-defined support-assistant behavior. CAT's optimizer operating instructions and bundled development guidance are evaluation infrastructure; the tests do not certify their separate development workflows.
- Instruction loading is derived from documented conventions rather than demonstrated by a harness instruction-file loading event.
- The active harness is Codex. CLAUDE.md contains @AGENTS.md for the alternative Claude harness; it is not a native Codex instruction-file convention and contributes no separate support requirement in this proposal.
- No project .cat/rules directory, symbolic links or ignored files needed by these tests were found. The tracked docs/handbook.md must remain available in the trial project copy.
- Variable probabilities define coverage choices, not estimates of real user-request frequencies.
- The proposed tests and deterministic control have not been executed. CAT must validate the control and conduct any confirmed campaign.
- Prompt files that no harness event reports loading were identified from documented loading rules rather than observed, so trials can load a different set of prompt files than production if the harness does not follow those rules.
