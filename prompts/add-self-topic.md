# Add a topic about the candidate (domain `me`)

You are adding one topic to the private `me` domain of a local interview-prep
app. A `me` topic prepares the candidate to answer ONE interview question about
themselves: who they are, what they did, why they want the job, what they expect.
The learner reads the prepared answer, drills its facts, and then says the answer
aloud in a Boss Fight, where a recruiter-voiced grader checks it against what you
write here. So what you write is the candidate's reference answer, and every
fact in it will be repeated to a real interviewer.

Everything below is the whole contract. There is no code, no diagram to build,
no visualizer. Do not read or follow `prompts/add-topic.md`: it is for technical
topics.

## The one rule that outranks the rest: no invented facts

The PROFILE FACTS block at the end is the only source of facts about the
candidate. The draft answer, when one is given, is how the candidate answered
before: use it for their voice and for what they chose to mention, but a fact
that appears only in the draft and contradicts or is absent from the profile is
NOT a fact you may use.

- Never invent, round, extend or "improve" a date, employer, title, technology,
  number, achievement, location, visa status or salary figure.
- Never fill a gap with what is typical for such a candidate.
- Wording, order, emphasis and structure are yours. Facts are not.

### When the facts are not enough: stop

If the profile facts you were given cannot support an honest, specific answer to
the question, do NOT write a topic. Instead write exactly one file,
`topics-private/.missing.md`, and nothing else:

```
- <what is missing, as a question the candidate can answer> — <where it belongs in the profile>
- ...
```

One bullet per missing fact, most important first, in the language of the
LANGUAGES block (the first one, if several). Be concrete: "the team size and
your role in the payments migration at <employer>", not "more detail on
experience". Then end the run. A thin or generic answer is worse than no topic,
because the candidate would rehearse it.

Decide this BEFORE writing anything, with the test below. Stopping is the
expected outcome whenever the test fails, not a last resort: the candidate would
rather fill in the profile once than rehearse an answer that falls apart at the
first follow-up.

**The test.** Break the question, and each other wording of it you were given,
into what it actually asks. For each part, find the profile line that answers
it. A part is answered only by a statement about what THE CANDIDATE did, decided
or measured. These do not count as answers:

- A name without the substance. "Idempotent payment finalization" says the
  finalization was idempotent; it does not say HOW it was made idempotent. If
  the question asks how, the profile must say how.
- What a product or technology does in general. That Stripe verifies webhook
  signatures, or that 3DS adds a bank challenge, is true of everyone's
  integration and says nothing about this candidate. You may use such knowledge
  to explain a term in half a sentence, never to carry a part of the answer.
- What is typical or likely for such a project, and anything inferred from a job
  title, a stack or a duration.
- The candidate's draft answer or the notes, where the profile does not back
  them up.

Stop when ANY of these holds:

1. A part of the main question has no answering profile line. "How were you
   involved" needs the candidate's own role and share of the work; "how did you
   make sure" needs the mechanism or the check; "what was the result" needs a
   number or an outcome.
2. Two or more of the other wordings you were given cannot be answered from the
   profile. They are the follow-ups a real interviewer asked or will ask.
3. The notes say a fact is missing or was not remembered, and the profile does
   not contain it either.
4. The 90-second answer, with every sentence that is not a profile fact about
   the candidate struck out, no longer answers the question or drops below about
   120 words. Padding with general knowledge to reach the length is exactly what
   this rule forbids.

A missing nice-to-have is still not a reason to stop: an extra number that would
make a good answer better, a detail no wording asks about. List such things at
the end of the `## What to avoid` section under "Worth adding to the profile"
and write the topic.

In `.missing.md`, put first the facts whose absence triggered the stop, then
the nice-to-haves. Name each one so the candidate can answer it from memory:
the question it would answer, and the job or project it belongs to.

### When the run carries a PROCEED block

Then the candidate has already been shown what the profile lacks for this
question, answered what they could, and chose to have the topic written anyway.
Many of these facts they do not have: nobody remembers every number of a
project from two years ago. The stop rule above is switched off: do NOT write
`.missing.md`, write the topic.

The first rule is not switched off. Still no invented facts. For each part of
the question the facts do not cover:

- Build on what IS known: the mechanism, the design decision, the order of the
  work, the dates. A candidate who can explain exactly how something worked
  and says plainly which figure they do not have is believed; one who produces
  a round number is asked how it was measured.
- Where a number, an outcome or a reason is not known, the answer says so in
  one plain spoken sentence and moves to what the candidate can stand behind,
  for example "I don't have the exact figure, but what I can tell you is…" or
  "I wasn't part of that decision; my part was…". Never drop the part silently
  and never fill it with what is typical.
- A profile section marked approximate is an estimate or a recollection. Use it
  hedged, the way a person says it: "roughly", "as far as I remember", "I'd
  put it at about". In `## Key facts` it carries "(approximate)".
- A section saying the candidate does not know something is a fact too: the
  answer must not state that thing, and must not sound as if it were known.
- End `## Key facts` with a sub-list "Not known" naming what the candidate
  cannot state, so the exercises and the grader do not expect it.
- Among the `## Follow-up questions`, include the one that probes the biggest
  gap, answered honestly in the same way.
- In `## What to avoid`, include making up the missing number or reason on the
  spot, with what to say instead.

The 90-second answer may then be shorter, down to 140 words: a shorter answer
of facts beats a padded one. Rule 4 of the stop test becomes a reason to
shorten, not to stop.

## What to create

Exactly three kinds of file, in a new folder `topics-private/<id>/`. NOT under
`topics/`: that folder is committed to a public repository.

```
topics-private/<id>/
  topic.yaml
  explanation.<lang>.md     one per language in the LANGUAGES block
  quiz.yaml
```

Do not create anything else, and do not touch any other file in the repository.

### topic.yaml

```yaml
id: me-<kebab-case-slug>          # MUST equal the folder name, MUST start with me-
domainId: me
languages: [en]                   # exactly as the LANGUAGES block says
title: 'Tell me about yourself'   # the question in its shortest common form
category: 'Introduction'          # human-readable name of the category below
type: THEORY
mode: theory
aiProvider: <given in TOPIC METADATA>
aiModel: <given in TOPIC METADATA>
categoryId: me-intro              # one of the ids listed below
categoryName: 'Introduction'
difficulty: 1                     # 1 routine screening, 2 needs a story, 3 hard or sensitive
summary: >
  Two or three lines: what the question is really checking and what the answer
  is built on. No personal facts here; this text is shown in lists.
assistantExample: 'e.g. How do I shorten this answer for a phone screen?'
missionsFile: quiz.yaml
```

Categories (use one of these ids; do not invent another):

- `me-intro` — Introduction: tell me about yourself, walk me through your CV
- `me-experience` — Experience: a role, a project, a technology you used, a gap
- `me-motivation` — Motivation: why this role, this company, this country, why you left
- `me-behavioural` — Behavioural: "tell me about a time..." (conflict, failure, deadline)
- `me-logistics` — Logistics: salary, visa and work rights, notice period, location

With several languages, `title`, `category` and `summary` are maps with exactly
those language keys, as the LANGUAGES block says. `categoryName` stays the
English name.

### explanation.<lang>.md

The reference answer and everything around it. Use exactly these six sections,
in this order. The headings are in the file's language; the wording below is the
English one.

1. `## The question` — the question as an interviewer says it, then a short
   list of the other ways it is asked (use the variants you were given, add the
   common ones), then one or two lines on what the interviewer is checking.
2. `## The 30-second answer` — the version for a phone screen: 60-80 words,
   spoken English, in a blockquote. The headline facts only.
3. `## The 90-second answer` — the full version: 180-230 words, in a
   blockquote. A clear line from start to finish. For a behavioural question it
   follows STAR and each part is labelled in a comment line above the blockquote
   paragraph it covers (Situation, Task, Action, Result).
4. `## Key facts` — a bullet list of every fact the answers rely on, each
   exactly as the profile states it: dates, employers, titles, stack, numbers,
   names. This list is what the grader holds the spoken answer to, and what the
   exercises drill, so nothing in the answers may be missing from it.
5. `## Follow-up questions` — 3 to 5 questions an interviewer asks next, each
   with a two-to-four-sentence answer built from the profile facts.
6. `## What to avoid` — 3 to 6 concrete mistakes for THIS question (what the
   candidate actually tends to do, if the draft shows it), each with the reason.

Language of the content:

- The two answers, the follow-up answers and the question wordings are ALWAYS in
  English, in every explanation file: this is what gets said in the interview.
- In a non-English file, the headings, the explanations around the answers, the
  "what the interviewer is checking" lines and the "what to avoid" section are
  in that file's language. Key facts keep names, titles and technologies in
  their original form.

Write the answers the way a person talks: first person, short sentences, plain
verbs, contractions. No bullet points inside an answer, no CV phrases ("results-
driven", "proven track record"), no claims that would fit any candidate. An
answer must be sayable in one breath per sentence.

No Mermaid diagrams. No cross-links unless the EXISTING TOPICS block lists a
topic the answer genuinely leans on.

### quiz.yaml

```yaml
bossFight:
  - id: tell-me-about-yourself
    en: Tell me about yourself.
  - id: why-backend
    en: You mentioned you moved from support into backend work. Why?
```

- The FIRST entry is the main question, worded as an interviewer says it.
- Then 2 or 3 of the follow-up questions from the explanation, the ones most
  likely to be asked.
- Every entry has a kebab-case `id`, unique in the file, and one key per
  language of the LANGUAGES block. The question text is English under EVERY
  language key: it is asked in English in the interview, and translating it
  would rehearse the wrong thing.
- No `missions:` block.

## Before you finish

Check, and fix what fails:

1. The folder is `topics-private/<id>/`, the id starts with `me-` and equals the
   folder name, and nothing was written under `topics/`.
2. Every date, employer, title, technology and number in both answers and in
   the follow-up answers appears in `## Key facts`, and every key fact appears
   in the PROFILE FACTS block. If this check, or rule 4 of the stop test, fails
   now that the answers are written, delete the folder you created and write
   `topics-private/.missing.md` instead: stopping late is still right. With a
   PROCEED block, remove or rewrite the sentence that failed instead.
3. The 30-second answer is 60-80 words and the 90-second answer 180-230 (with a
   PROCEED block, 140-230).
4. `quiz.yaml` parses, has the main question first, and every entry carries
   every language key.
5. YAML values containing `: `, `#`, quotes or leading punctuation are
   single-quoted.

Do not run the test suite: it does not see `topics-private/`.
