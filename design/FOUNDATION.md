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
| `night-950` | `#080B16` | Main app background |
| `night-900` | `#0D1222` | Secondary background |
| `surface-800` | `#151D32` | Cards and panels |
| `surface-700` | `#202B45` | Elevated surfaces |
| `violet-500` | `#8B5CF6` | Primary magical accent |
| `blue-500` | `#438BFA` | Secondary accent |
| `teal-400` | `#2DD4BF` | Positive/active accent |
| `text-primary` | `#F4F6FF` | Main text |
| `text-secondary` | `#A7B0C5` | Supporting text |
| `border-subtle` | `#303B55` | Quiet borders |
| `danger-500` | `#F87171` | Errors and destructive actions |

Use gradients sparingly: violet-to-blue for primary emphasis, and dark navy overlays over artwork to preserve text contrast. Never use accent colors as large, high-luminance page backgrounds.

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
