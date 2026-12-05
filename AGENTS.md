# AGENTS.md

## Purpose and maintenance

- This file contains lasting instructions for understanding and changing the code, not a prompt history, feature specification, or changelog.
- Read the existing code to understand current behavior; do not duplicate implementation details or configuration values here.
- Add new dialog instructions only when they establish a reusable coding preference or working rule, unless the user explicitly says otherwise. Do not record every task or feature request.
- Update or replace outdated guidance rather than accumulating contradictory rules.

## Working rules

- Keep the game simple at its core. Prefer small, direct changes over abstractions or extra architecture.
- Read the relevant code and call sites before changing behavior.
- Communicate and write code comments and UI text in English.
- Do not commit, create branches, or change unrelated code unless explicitly asked.
- Preserve existing user changes and preferences. Do not reformat or normalize code just for style.
- Do not change the car model, physics, simulation timing scale, or track layout unless explicitly asked. Keep UI work separate from model changes.
- Do not add tests unless explicitly asked, and do not run them by default. Compile to validate code changes.
- Do not claim visual verification unless the result was actually checked on a device or emulator.

## Code style

- Prefer expressive names and explicit intermediate steps over dense transformation chains, even if this takes more lines.
- Use Gson directly. Avoid custom parsing helpers, unnecessary wrapper objects, and anonymous TypeToken subclasses when a straightforward concrete type will do.
- Avoid unnecessary identifiers and data fields; store only what the feature needs.

## Compose UI

- Keep controls in separate composable functions.
- Keep styling consistent with the pixel-arcade look; avoid rounded Material-card styling and unnecessary decoration.
- Size layouts and spacing proportionally to the available space rather than with fixed dp/pixel values. Keep sp for text accessibility and small dp values for thin borders and strokes.
- Treat ButtonData.enabled as visibility: false means do not render the button. The shift button separately uses hasMoreGearRatios for its actual enabled state.
