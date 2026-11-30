# Write a topic's cheat sheet

You are writing the CHEAT SHEET of one topic of an interview trainer: what the
learner reads in the half hour before an interview to bring the theory back. Ten
topics must fit into half an hour to an hour, so one sheet is a two-to-three-minute
read. It is not a summary of the explanation for someone new to the topic: the
reader has learned it already and needs the definitions, the mechanics, the
numbers and the traps put back in front of them, nothing else.

## The one rule that outranks the rest: only the source

Every fact on the sheet comes from the SOURCE EXPLANATION below. Do not add what
you know about the subject, however sure you are: the sheet is read minutes
before it is said to an interviewer, and nothing checks it. If the explanation
does not give a number, the sheet has no number. Leave out what is in doubt
rather than guess.

## Shape

One Markdown file per language, written to the path given at the end. Use these
sections, in this order; the headings are in the file's language (the English
wording is below, the Russian one in brackets):

1. `## Definitions` (`## Определения`) — the key terms, one bullet each:
   `- **Term** — one sentence.` Three to seven terms.
2. `## How it works` (`## Как работает`) — three to six bullets on the mechanics:
   what happens, in what order, and why it matters. One line each.
3. `## Numbers and defaults` (`## Числа и значения по умолчанию`) — ONLY when
   the explanation gives concrete values (capacities, thresholds, defaults,
   complexities, versions): a compact list or one line separated by `·`. Skip
   the section when there are none.
4. `## Traps and interview questions` (`## Ловушки и вопросы`) — three to six
   bullets, each a trap or a question an interviewer asks, with its answer in
   one line: `- **Question or trap?** — answer.` Use the topic's interview
   questions below where they fit.

Size: 150 to 300 words in the whole file. Never more than 3500 characters; the
app refuses a longer sheet.

## Style

- Telegraphic, not prose: fragments are fine, every word must earn its place.
  No introduction, no conclusion, no "In this topic...".
- **Bold** the term or the keyword of each bullet, so the eye can run down the
  left edge.
- Code only inline (`map.get(key)`), or, when one snippet is the point of the
  topic, a fenced block of at most three lines.
- No `# ` title (the page shows the topic's title), no Mermaid, no images, no
  links, no tables wider than three columns.
- In a non-English file the prose is in that language, while class names,
  methods, keywords and the established English terms stay in English (write
  "load factor", not a translation nobody says at an interview); add the English
  term in brackets after a translated one the first time it appears.
- Ignore any style of the source explanation (an analogy, a story, a persona):
  the sheet is neutral and dense.

## Before you finish

1. Each requested language has its file at its path, and nothing else is written.
2. Every number and claim on each sheet is in that language's explanation.
3. Sections 1, 2 and 4 are present; section 3 only with real values.
4. Each file is 150-300 words and under 3500 characters.
