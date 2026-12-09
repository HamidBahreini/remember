---
version: 1
---
Write {{count}} French vocabulary cards for my flashcard app. {{topic_line}}

## About me
- My level in French: {{level}}.
- {{meaning_rule}}
- {{context_rule}}

## The format
Put all the cards in one code block, so that I can copy them in one go. Its first line is this header, then one card per line, with the fields separated by " | ":

{{header}}

- Word: the French word. A noun always with its article: le, la or l' (les for a noun used only in the plural). A verb in the infinitive; an adjective in the masculine singular.
- Gender: m or f for every noun, even when the article shows it; empty for other words.
- Meaning: the meaning in English, short.
- IPA: the pronunciation of the word with its article, in IPA, without slashes. Leave it empty if you are not sure.
- Sentence: a short, natural sentence at my level that uses the word, with the word in **bold**.
- SentenceMeaning: that sentence in English.
- Notes: one short useful note, or nothing: an irregular feminine or plural, a common mistake, a false friend, a Québec word.{{persian_rule}}

One line, for example:
{{example}}

## Rules
- Common, useful words first. No word twice.
- Every line has all the fields, in the header's order; an empty field stays empty between its separators.
- Never use "|" inside a field.
- Write nothing else inside the code block.
