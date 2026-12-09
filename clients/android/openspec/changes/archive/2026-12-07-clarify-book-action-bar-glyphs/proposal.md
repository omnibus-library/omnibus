# Proposal

## Why

A TestFlight tester on iOS could not tell what the two round buttons beside the book page's main action did (omnibus-library/omnibus#3027). The Listen button's four level bars read as a stats chart, and the book with sound waves on Immersive read doesn't say "read with the audiobook playing". Android draws the same bars, so it has the same problem (omnibus-android#443).

## What Changes

- Listen shows the headphones, on its round button and on the main button while it listens, in place of the four level bars.
- Immersive read shows the open book with a small headphones badge in its corner, and its spoken label becomes "Read along".
- Listen no longer pulses its bars when tapped. Its ripple acknowledges the tap.
- The OpenSpec spec for the book page action bar is added, describing its buttons, glyphs and labels.

## Out of Scope

- The bar's layout, sizes, colours and order.
- Renaming the Immersive read types, test tag and string key, which stay as they are.
- A replacement for the Listen pulse.

## Capabilities

### New Capabilities

- `book-action-bar`: the round buttons beside the book page's main button, and the glyphs on those buttons and the main button.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/bookdetail/actionbar/` (the glyphs, the round buttons, the main button), and the Read along string in `res/values/strings_book_detail_listen.xml`.
- **Tests:** a new screenshot test of the bar, and the instrumented round button tests that hooked the pulse.
- **Server:** none.
