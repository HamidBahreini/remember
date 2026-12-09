---
version: 1
---
Write {{count}} gap sentences in {{language}} for my flashcard app. {{topic_line}}

## About me
- My level in {{language}}: {{level}}.
- {{meaning_rule}}
- {{context_rule}}

## The format
Put all the cards in one code block, so that I can copy them in one go. Its first line is this header, then one card per line, with the fields separated by " | ":

{{header}}

- Text: one short, natural sentence in {{language}}, at my level. The words to remember go between {{c1:: and }}. Usually one gap; a second gap in the same sentence would be {{c2::…}}.
- Meaning: {{gap_meaning_rule}}
- Extra: one short explanation (why this form, a rule, a common mistake), or nothing.

One line, for example:
{{example}}

## Rules
- Useful, everyday sentences. Each sentence practises one thing.
- Every line has all the fields, in the header's order; an empty field stays empty between its separators.
- Never use "|" inside a field.
- Write nothing else inside the code block.
