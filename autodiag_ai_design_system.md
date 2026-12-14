---
name: "AutoDiag AI — Automotive Cockpit Design System"
description: "Dark-mode Material Design 3 visual system for AutoDiag AI, pairing deep midnight navy surfaces with electric cyan and semantic telemetry accents."
---

## Overview

AutoDiag AI is an intelligent personal vehicle health monitoring application for Android (360–430 dp) that blends the precision of a modern automotive digital cockpit with the calm clarity of a personal health assistant. Rather than overwhelming drivers with raw OBD-II fault codes, the interface surfaces long-term health trends, early anomaly detection, fuel efficiency baselines, and predictive maintenance guidance.

The visual language is rooted in **Material Design 3** adapted for high-legibility dark-mode automotive environments—maintaining crisp readability under both bright daylight glare and low-light night driving. Surfaces step outward in deep midnight navy and slate tiers with subtle 1px borders, clean geometric typography, thin-line automotive iconography, and restrained semantic color coding.

## Colors

The palette is strictly dark-first, anchored by deep midnight navy backgrounds (`#080D16`, `#101824`) and slate-navy cards (`#151F2E`) framed by subtle `#263448` borders. Pure `#000000` is avoided to prevent text halation.

- **Primary Accent (`#00C8FF`):** Electric cyan reserved for primary actions, active navigation states, live telemetry indicators, and AI insight highlights.
- **Healthy Status (`#22C997`):** Emerald green indicating optimal system health, positive mileage trends, and connected OBD-II status.
- **Warning Status (`#FFB547`):** Amber reserved for observed abnormalities, approaching maintenance intervals, and non-critical advisories.
- **Critical Status (`#FF5263`):** Red strictly reserved for confirmed mechanical or electrical faults requiring immediate attention.

```yaml
colors:
  surface: "#080D16"
  on-surface: "#F5F7FA"
  surface-secondary: "#101824"
  on-surface-secondary: "#F5F7FA"
  surface-card: "#151F2E"
  on-surface-card: "#F5F7FA"
  surface-elevated: "#1C293D"
  on-surface-elevated: "#F5F7FA"
  primary: "#00C8FF"
  on-primary: "#001F2A"
  primary-container: "#003546"
  on-primary-container: "#BEE9FF"
  healthy: "#22C997"
  on-healthy: "#002115"
  healthy-container: "#003827"
  on-healthy-container: "#68FCC6"
  warning: "#FFB547"
  on-warning: "#291800"
  warning-container: "#452B00"
  on-warning-container: "#FFDDB4"
  critical: "#FF5263"
  on-critical: "#40000A"
  critical-container: "#680016"
  on-critical-container: "#FFDAD9"
  text-primary: "#F5F7FA"
  text-secondary: "#94A3B8"
  outline: "#263448"
  outline-subtle: "#1E293B"
```

## Typography

**Inter** serves as the unified typeface across headlines, UI labels, and telemetry body copy. Its tall x-height, open apertures, and native tabular numeral support (`tabular-nums`) ensure instant scannability for health scores, fuel efficiency figures, and diagnostic timestamps on 360–430 dp Android viewports.

```yaml
typography:
  display-lg:
    fontFamily: "Inter"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 42px
    letterSpacing: -0.75px
  display-lg-mobile:
    fontFamily: "Inter"
    fontSize: 32px
    fontWeight: 700
    lineHeight: 38px
    letterSpacing: -0.5px
  headline-lg:
    fontFamily: "Inter"
    fontSize: 22px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: -0.25px
  headline-md:
    fontFamily: "Inter"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: -0.15px
  title-lg:
    fontFamily: "Inter"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  title-md:
    fontFamily: "Inter"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0px
  body-lg:
    fontFamily: "Inter"
    fontSize: 15px
    fontWeight: 400
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Inter"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 19px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Inter"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.1px
  label-lg:
    fontFamily: "Inter"
    fontSize: 14px
    fontWeight: 500
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Inter"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.2px
  label-sm:
    fontFamily: "Inter"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 14px
    letterSpacing: 0.3px
```

## Layout & Spacing

The layout uses a **Fluid Mobile Grid** optimized for Android screens from 360 dp to 430 dp, anchored by a `16px` horizontal page margin and a strict `4px`/`8px` spacing scale. Two-column metric grids use `12px` gutters with equal-height card rows, while major dashboard sections breathe with `20px`–`24px` vertical separation.

```yaml
spacing:
  xs: 4px
  sm: 8px
  md: 12px
  lg: 16px
  xl: 20px
  2xl: 24px
  3xl: 32px
```

## Elevation & Depth

Hierarchy is achieved through **tonal surface layering** paired with **crisp 1px ghost borders (`#263448`)** rather than heavy drop shadows or excessive neon glows. The primary canvas sits at `#080D16`, recessed bars and navigation containers sit at `#101824`, and interactive cards step forward to `#151F2E`. Subtle linear gradients are permitted only as faint directional surface tints (`#151F2E` to `#101824`), never as bright neon halos.

## Shapes

Following Material Design 3 principles, primary dashboard cards use generous `16px` (`lg`) corner radii, nested metric tiles and icon containers use `12px` (`md`), and status badges, timeframe selectors, and primary action buttons use `9999px` (`full`) pill geometry.

```yaml
rounded:
  sm: 6px
  DEFAULT: 10px
  md: 12px
  lg: 16px
  xl: 20px
  full: 9999px
```

## Motion & Micro-interaction

Motion is crisp, purposeful, and instrument-like. State changes on timeframe pills and system cards respond within `120ms` using an `ease-out` curve, while bottom sheets or diagnostic panels enter over `240ms` with Material 3 standard deceleration. Respect `prefers-reduced-motion` and animate only `transform`, `opacity`, and color.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 240ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 160ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of Voice:** Calm, analytical, and reassuring—like an experienced master technician paired with a smart co-pilot. Avoid alarmist phrasing for minor baseline deviations; clearly distinguish *Observed Abnormalities* (monitoring recommended) from *Confirmed Faults* (action required).
- **Capitalisation:** Sentence case for insights, descriptions, and recommendations; Title Case for section headers, vehicle names, and primary CTA buttons (`View Health Report`, `View Analysis`, `View Trip Details`).
- **Numbers & Units:** Always use `tabular-nums` for telemetry. Default fuel efficiency to `km/L` (with `L/100 km` and `MPG` unit toggles), distance in `km`, and relative sync times in concise form (`Synced 2m ago`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Tabs** → `@components/tabs.html` — `tabs-horizontal`, `tabs-with-icon`
- **Typography** → `@components/typography.html` — `typography-display`, `typography-body`, `typography-label`
