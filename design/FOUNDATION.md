# Wolf Castle — Design Foundation

**Product:** Wolf Castle  
**Publisher:** Sapo Games  
**Copyright:** © 2026 Sapo Games. All Rights Reserved.

This document defines the shared visual foundation for the Android app. It is the source of truth for future Jetpack Compose screens.

## Product and visual direction

- A polished social werewolf game with a mysterious, cinematic night-world atmosphere.
- Original Wolf Castle identity and original/licensed artwork only; do not reuse Wolvesville branding or proprietary assets.
- Arabic is the default locale. English is supported through an in-app language setting.
- Layout direction must follow the active locale (RTL for Arabic, LTR for English).
- Visual customization is cosmetic only and must never provide gameplay advantages.

## Color tokens

| Token | Hex | Usage |
|---|---|---|
| `night-950` | `#131E26` | Main app background (approved palette) |
| `night-900` | `#2A3E4C` | Secondary background / atmospheric slate |
| `surface-800` | `#172630` | Cards and panels |
| `surface-700` | `#22343F` | Elevated surfaces |
| `bronze-500` | `#B98545` | Primary buttons and antique metal trim |
| `steel-400` | `#91A8B2` | Secondary steel and moonlit accents |
| `silver-100` | `#DCE7EB` | Highlight text, moonlight and progress |
| `text-primary` | `#F4F6FF` | Main text |
| `text-secondary` | `#A7B0C5` | Supporting text |
| `border-subtle` | `#405663` | Quiet borders |
| `danger-500` | `#F87171` | Errors and destructive actions |

Use moonlit slate gradients between `#2A3E4C` and `#131E26`. Use weathered bronze for primary actions, steel/silver for secondary actions, and restrained amber light in artwork. Purple is not part of the approved identity. Keep readable dark overlays over artwork.

## Typography

- Use a high-quality Arabic-capable font family (Noto Sans Arabic or a verified bundled alternative).
- Keep a consistent type scale: display, headline, title, body, label, and caption.
- Use medium/semibold weights for headings and buttons; regular for body copy.
- Verify Arabic shaping, punctuation, numerals, truncation, and mixed Arabic/English strings on-device.

## Shape, spacing, and elevation

- Base spacing unit: 4 dp.
- Standard screen gutters: 20 dp; compact gutters: 16 dp.
- Cards: 18–24 dp corner radius.
- Buttons and inputs: 14–18 dp corner radius.
- Use subtle borders and restrained elevation; avoid excessive glow or glass effects.
- Keep touch targets at least 48 dp.

## Shared components

Build reusable Compose components before individual screens:

1. Primary, secondary, and quiet buttons, including loading/disabled states.
2. Text fields with labels, helper text, validation, password visibility, and RTL support.
3. Standard, elevated, and outlined cards.
4. Avatar with optional frame and online indicator.
5. Profile header with cover artwork, avatar, player name, unique player ID, title, and badges.
6. Section headers, chips, tabs, dialogs, snackbars, and empty/loading/error states.
7. Navigation components with clear selected states.

All components must use the shared tokens rather than hard-coded screen-specific colors and dimensions.

## Motion and atmosphere

- Use short, purposeful transitions (roughly 160–260 ms for common UI changes).
- Use Lottie only for small decorative moments and meaningful feedback.
- Background fog/particles must be subtle, low-contrast, non-interactive, and disabled or reduced when battery/performance settings require it.
- Respect Android animator-duration settings and provide reduced-motion behavior.
- Never let animation obscure text, controls, or gameplay information.

## Accessibility and quality gates

- Maintain readable contrast and scalable text.
- Provide content descriptions for meaningful icons and artwork.
- Do not communicate status through color alone.
- Test Arabic RTL and English LTR layouts, small screens, large font sizes, and dark environments.
- Keep gameplay information visually clearer than decorative effects.

## Screen implementation order

1. App theme, tokens, typography, shapes, and reusable components.
2. Splash and authentication (sign in, create account, password recovery).
3. Home and primary navigation.
4. Player profile and profile customization.
5. Friends, search, and friend requests.
6. Public/private rooms and invitations.
7. Match UI, then text and voice chat integration.

## Non-goals for this foundation

- This document does not claim that the complete game, backend, voice service, or matchmaking is implemented.
- Do not replace or delete the existing voice prototype during the design-foundation phase.


## Approved visual identity — locked reference

The three approved reference visuals are authoritative for all future screens and app artwork:
1. Main menu concept: twin wolf crest, full moon, foggy medieval village, gold ONLINE action, steel OFFLINE action, friend shortcut and four-tab metallic navigation.
2. Player profile concept: human/werewolf portrait in an ornate circular frame, rank ribbon, blue-silver XP bar, hooded character artwork, statistics, favorite role portraits, achievement medallions and matching bottom navigation.
3. App icon: full-bleed square snarling charcoal werewolf with amber eyes, gothic castle, bright full moon, slate-blue night fog; no text, no frame, no rounded corners in the source artwork.

### Mandatory art direction
- Semi-realistic 2D dark gothic fantasy illustration, crisp ink contours and painterly shading.
- Deep slate-blue night world; exact base colors are `#131E26` and `#2A3E4C`.
- Ornate antique dark metal and weathered bronze frames; silver/steel secondary trim.
- Moonlit blue rim light, warm amber windows and subtle atmospheric fog.
- Never substitute generic purple gradients, neon cyberpunk elements, emoji-heavy UI, or flat generic cards for the approved art direction.
- Keep every interactive control as a real Compose control; reference artwork is not a flattened, non-interactive screen.

### Screen family to complete
- Splash and authentication (login, registration, password recovery).
- Main village / home menu.
- Public and private rooms, room lobby, host controls and invitations.
- Match setup and role selection.
- Day discussion, voting, night actions and results.
- In-game text chat and LiveKit voice room controls.
- Friends, friend requests and player search.
- Player profile, customization, role collection, achievements and statistics.
- Rewards/inventory and settings (language, audio, privacy, notifications).

A screen is not complete merely because it renders: every visible action must have a real destination and a loading, success, empty, and error state where applicable.
