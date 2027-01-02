# Accessibility

What the app does and how it was checked. It has not been tested with TalkBack or Switch Access on a
physical phone, or with disabled learners.

## Built in

- Text contrast of at least 4.5:1 and essential edges of at least 3:1, in light and dark (`ContrastTest`).
- Controls at least 48 dp, no overlapping controls, no clipped or cut-off text on the main journey (welcome,
  setup, a lesson, the library, a word, progress and settings) in nine window sizes from 320×480 to
  1280×800 dp, portrait and landscape, including 360×640 dp at 200% text and two larger windows at 150%
  (`LayoutCoverageTest`). Other sizes at 200% were not checked.
- Headings are marked for screen readers. Answer feedback and progress of long installs are announced, and
  focus moves to **Continue** after an answer.
- Right and wrong are shown with an icon and words, never colour alone.
- Typed answers can be sent from the keyboard.
- Without a usable voice, lessons show the text instead. Items that test listening itself can be skipped
  without penalty.
- No time limits, no hidden gestures, nothing that needs haptics.
- One short fade between screens, which follows the system's animation setting.

## Checked on an emulator for 0.1.0-alpha.3

At 200% text on a phone-sized screen: Today, Learn, the AI sentence checker, and the starting-point check from
its introduction through a question and the stop dialog to the result stayed readable and scrolled.

## Checked on an emulator for 0.1.0-alpha.2

At 200% text on a 360 dp wide screen: Today, Learn, Library, Progress, Settings, Sentence feedback, a teaching
card and a question stay readable and scroll; the teaching card now shows the meaning before the offer of a
voice. On an 800×1280 dp tablet the app uses a side rail and keeps content in a readable column. A lesson keeps
its question and selected answer through rotation.
