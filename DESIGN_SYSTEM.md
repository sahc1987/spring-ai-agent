# Design System: Store Ops Agent

Status: Complete

## Tone and brand

Friendly internal tool: neutral grays, one blue accent, a warm yellow for the user's own messages, soft rounded cards. The chat is a classic two-sided conversation with a generic bot icon for the agent and the user's initials. No logos, no real brand marks, no mascots or photos. Copy is short and direct, in sentence case, verb-first buttons ("Approve refund", "New chat"). No exclamation marks, no "successfully".

## Color tokens (light + dark)

Defined as CSS variables in `frontend/src/styles/tokens.css` and mapped into Tailwind (`theme.extend.colors`). The theme toggle has three states, System / Light / Dark (default System, which follows `prefers-color-scheme`). It sets `data-theme` on `<html>` and is saved in `localStorage`. Components use tokens only, never raw hex.

| Token | Light | Dark | Use |
| --- | --- | --- | --- |
| `--bg` | `#F7F6F2` | `#191918` | Page background |
| `--surface` | `#FFFFFF` | `#232322` | Chat panel, cards |
| `--surface-muted` | `#F1EFE8` | `#2C2C2A` | Order-number chips, table header |
| `--border` | `#D3D1C7` | `#444441` | Decorative hairlines and dividers only |
| `--border-strong` | `#7A7974` | `#888780` | Input, textarea and secondary-button outlines (3:1 minimum) |
| `--text` | `#2C2C2A` | `#F1EFE8` | Body text |
| `--text-muted` | `#5F5E5A` | `#B4B2A9` | Secondary text, timestamps |
| `--accent` | `#185FA5` | `#85B7EB` | Primary buttons, links, focus ring |
| `--accent-bg` | `#E6F1FB` | `#0C2A47` | Agent avatar; at 40% it tints the chat background |
| `--on-accent` | `#FFFFFF` | `#042C53` | Text on accent buttons |
| `--success` | `#3B6D11` | `#97C459` | Approved, delivered |
| `--warning` | `#854F0B` | `#EF9F27` | Late orders, pending |
| `--danger` | `#A32D2D` | `#F09595` | Denied, errors |
| `--user-bubble` | `#FBD46D` | `#5C4513` | User message bubble and user avatar |
| `--on-user-bubble` | `#2C2C2A` | `#FBECCC` | Text on `--user-bubble` (9.8:1 light, 7.8:1 dark) |

Checked with the WCAG formula: every text token on `--bg`, `--surface`, `--surface-muted` and `--accent-bg` is 5.4:1 or higher in light and 6.3:1 or higher in dark; `--on-accent` on `--accent` is 6.5:1. `--border` is 1.3 to 1.8:1, so it is never the only edge of a control; `--border-strong` is 3.8:1 or higher (WCAG 1.4.11).

## Typography scale

System font stack: `ui-sans-serif, system-ui, "Segoe UI", Roboto, sans-serif`; code and order numbers in `ui-monospace, "Cascadia Code", monospace`. Two weights: 400 and 500.

| Token | Size / line height | Use |
| --- | --- | --- |
| `text-xs` | 12 / 16 px | Timestamps, badges |
| `text-sm` | 14 / 20 px | Chat messages, tables (default) |
| `text-base` | 16 / 24 px | Inputs, login form |
| `text-lg` | 18 / 28 px | Panel titles |
| `text-xl` | 22 / 30 px | Page title |

## Spacing and radius scale

- Spacing: Tailwind 4 px scale; use 1, 2, 3, 4, 6, 8 (4 to 32 px) only.
- Radius: 6 px for buttons and inputs; 16 px for chat bubbles and chat cards, with the corner next to the avatar at 2 px; the chat input is a pill; full for badges, avatars and the send button.
- Borders 1 px; a small soft shadow (`shadow-sm`) only on chat bubbles, the chat header card, the confirm card and the chat input; no gradients.
- Hit targets: at least 24 x 24 px (WCAG 2.2 target size); icon buttons are 32 x 32 px, primary buttons 36 px tall.

## Core components

| Component | Notes |
| --- | --- |
| `AppShell` | Top bar (title, language toggle, theme toggle, user menu) + sidebar + main panel |
| `LoginForm` | Visible labels, error shown under the form and announced with `role="alert"`, focus moves to the error after a failed attempt |
| `SessionList` | Sidebar list of chat sessions grouped Today / Earlier, one line each (title, then time or date in monospace); the open chat has a 2 px accent bar on the left. "New chat" is a secondary button |
| `ChatHeader` | Card at the top of the chat: agent icon with a green online dot, the app name as the page `h1`, and a one-line subtitle ("Orders · Refunds · Policies"); on small screens it also holds the chat-list menu button |
| `ChatThread` | Bubbles in a centered column up to 48 rem wide. Agent messages are on the left in a `--surface` bubble with a bot-icon avatar; user messages are on the right in a `--user-bubble` bubble with the user's initials. Each bubble has its time under it, and a visually hidden "You" / "Agent" label, because the avatars are decorative. Long words wrap anywhere, so nothing scrolls sideways. The empty state is one agent bubble with the hint text. Order numbers render in monospace on `--surface-muted`. Agent replies render Markdown (lists, tables, bold) with no raw HTML. Auto-scroll only when the user is already at the bottom; otherwise show a "New messages" button. Times are always visible |
| `TypingIndicator` | Agent bubble with three bouncing dots and a visually hidden "Agent is thinking" while waiting; text "Checking orders" when a tool runs; replaced by the answer |
| `MessageError` | Inline error under a failed message with a Retry button; 429 shows "You've hit the message limit. Try again in N seconds." |
| `ChatInput` | A rounded pill: a textarea that grows with its content (Enter sends, Shift+Enter new line) and a round primary send button; the pill's outline is the focus ring. Visually hidden label; counter shown from 1800 characters on; input stays enabled while the agent answers, send is blocked until it finishes |
| `ToolCallChip` | Small muted chip under an agent message: "Looked up ORD-1042" |
| `ConfirmCard` | One rounded card on `--surface` with an accent border, above the input: "Refund to confirm" label, order (monospace), amount, reason, Confirm / Cancel. Field names are visually hidden but read by screen readers |
| `ApprovalsTable` | Manager screen: pending refunds with Approve / Deny and a note field |
| `StatusBadge` | Order and refund states, colored with success / warning / danger |
| `Button` | `primary` (accent fill), `secondary` (border), `ghost`; one primary per view, except one per row in `ApprovalsTable` |
| `EmptyState`, `ErrorBanner`, `Spinner` | Every async view has loading, empty and error states |

## Responsive breakpoints

Tailwind defaults. Desktop first:
- `lg` (1024 px) and up: sidebar always visible.
- `md` (768 px): sidebar collapses to a drawer behind a menu button.
- Below `md`: single column; `ApprovalsTable` becomes stacked cards.

## Accessibility target

WCAG 2.2 AA:
- 4.5:1 text contrast in both themes; visible 2 px focus ring in `--accent`.
- Full keyboard use: tab order, Enter to send, Escape closes the drawer.
- The thread is a `role="log"` list; a separate visually hidden `aria-live="polite"` region announces each agent reply once it is complete (never token by token). Buttons and icon-only controls have `aria-label`.
- Target size at least 24 x 24 px; focus is never hidden behind the top bar or drawer (WCAG 2.4.11).
- `prefers-reduced-motion: reduce` turns off the typing-dot animation, drawer slide and smooth scroll.
- Form errors linked with `aria-describedby`; status is never shown by color alone (badge text too).

## Languages / i18n

- UI in Spanish and English with a toggle in the top bar; default from the browser language, saved in `localStorage`.
- `react-i18next` with `frontend/src/i18n/es.json` and `en.json`; no hard-coded UI strings.
- The agent answers in the language of the user's message, independent of the UI language.
- Dates and money with `Intl.DateTimeFormat` and `Intl.NumberFormat` in the active locale (USD).

## Icons and imagery

- `lucide-react` outline icons, 16 px inline and 20 px in buttons, `aria-hidden` when decorative.
- No photos or illustrations. Empty states use one icon plus text and an action ("New chat").

## Motion

- Hover and state changes 150 ms, drawer 200 ms, ease-out; nothing animates width or height.
- All motion is off under `prefers-reduced-motion: reduce`.
- No logos or trademarks of real companies.
