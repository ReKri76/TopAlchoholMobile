# AGENTS.md

## General rules

- Keep the game simple at its core. Prefer small, direct changes over abstractions or extra architecture.
- Communicate and write code comments and UI text in English.
- Do not commit, create branches, or change unrelated code unless explicitly asked.
- Preserve existing user changes and preferences. Do not reformat or "normalize" code just for style.
- Do not add tests unless explicitly asked, and do not run them by default. Compiling is enough to validate a change.
- Do not claim visual verification unless the result was actually checked on a device or emulator.
- Add any extra instructions given in the dialog to this file, unless the user explicitly says otherwise.

## Do not change unless explicitly asked

- The car model and physics, including the existing simulation timing scale.
- The track: the car drives from the bottom to the top of the screen between fixed vertical boundaries. Do not move or redesign the barriers when changing car or UI behavior.

## Car

- The car uses `R.drawable.car`. Keep it visible, small, and positioned above the bottom controls.
- RPM, not speed, controls vibration.

## UI

- Use a pixel-style arcade drag-racing look. Avoid rounded Material-card styling and decorative layers around the car.
- Show time, travelled meters, and speed. Do not show RPM.
- Keep each control in its own composable function.
- If `ButtonData.enabled == false`, do not render the button at all (do not show it as disabled).
  - Exception: the shift button may be rendered during a race and disabled when no higher gear is available.
- Size layout and spacing proportionally to the available space rather than with fixed `dp`/pixel values.
  - Keep `sp` for text, and small `dp` values for thin borders and strokes where appropriate.

## Race flow

1. Launch starts the tree-light sequence, and the main button becomes Start.
2. Each light transition waits a random 500–1000 ms.
3. When green appears, elapsed time starts, but the car does not move until Start is tapped.
4. Tapping Start before green is a false start and loses the race.
5. Restart resets the race state.

## Results and persistence

- Persist best times with DataStore preferences and Gson, used directly: no UUIDs, no race-result wrapper objects, no custom Gson parsing helpers.
- Store only the ten fastest unique times. An equal time is not added again.
- Keep the leaderboard's behavior and styling consistent with the main arcade UI.
- Keep result-saving logic explicit and easy to follow. Prefer named intermediate steps over compact transformation chains, even if this takes more lines.
- Avoid anonymous Gson `TypeToken` subclasses for race times. Use `Array<Double>::class.java` and convert to a list; serialize directly with Gson.
- Round race times to the nearest millisecond before saving and checking uniqueness, so stored precision matches the three-decimal display.
