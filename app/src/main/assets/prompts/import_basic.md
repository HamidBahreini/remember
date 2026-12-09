---
version: 1
---
Write {{count}} flashcards in {{language}} (front and back) for my flashcard app. {{topic_line}}

## About me
- My level in {{language}}: {{level}}.
- {{meaning_rule}}
- {{context_rule}}

## The format
Put all the cards in one code block, so that I can copy them in one go. Its first line is this header, then one card per line, with the fields separated by " | ":

{{header}}

- Front: a word or expression in {{language}}.
- Back: {{back_rule}}

One line, for example:
{{example}}

## Rules
- Common, useful words and expressions first. Nothing twice.
- Every line has both fields.
- Never use "|" inside a field.
- Write nothing else inside the code block.
