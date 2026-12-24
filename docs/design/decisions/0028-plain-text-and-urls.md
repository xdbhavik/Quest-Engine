# 0028. Text is stored as cleaned plain text, and URLs must be web URLs

## Context

§10 asks for sanitizing. Learners write text such as `vector<int>` that HTML sanitizers would damage.

## Decision

- "Sanitize" means plain text: remove control characters (descriptions and goals keep line breaks and tabs), unpaired
  surrogates and bidirectional overrides, then NFC and trim. Lengths are checked after cleaning. Zero-width characters
  and direction marks are kept, so a title made only of them is accepted.
- Markup is stored as written. The frontend must render it as text, never as HTML.
- Text over 4 times its field's maximum is not normalized, because NFC on long runs of combining marks is quadratic.
- A resource URL is ASCII, `http` or `https`, with a host and no user info, spaces or backslashes, at most 1000
  characters. It is not trimmed, and the server never fetches it.

## Source

Project plan §10; implementation plan 1.4.7.
