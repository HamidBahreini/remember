---
version: 1
---
Write {{count}} phrases to say in {{language}} for my flashcard app: I read a situation and say the phrase aloud. {{topic_line}}

## About me
- My level in {{language}}: {{level}}.
- {{meaning_rule}}
- {{context_rule}}

## The format
Put all the cards in one code block, so that I can copy them in one go. Its first line is this header, then one card per line, with the fields separated by " | ":

{{header}}

- Situation: {{situation_rule}}
- Phrase: what a native speaker would naturally say there, in {{language}}: spoken, not written style, at my level or a little above.
- Example: another natural way to say it, or nothing.
- Notes: one short useful note (formal or informal, a common mistake, a word to watch), or nothing.

One line, for example:
{{example}}

## Rules
- Situations from everyday life, work and services, the kind I meet often.
- Every line has all the fields, in the header's order; an empty field stays empty between its separators.
- Never use "|" inside a field.
- Write nothing else inside the code block.
