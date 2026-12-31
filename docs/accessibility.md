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
