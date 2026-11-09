# Color Alpha Compatibility

## Stored Format

Calendar colors and individual event label colors accept `#RRGGBB` and `#RRGGBBAA`.
In the eight-digit form, the last two hexadecimal digits are alpha. For example,
`#FF000080` is half-transparent red and `#00FF0000` is fully transparent green.
Six-digit colors remain opaque. Android, Web, and the shared API schema use this
same ordering.

New and updated values are validated at the shared API boundary. Calendar response
schemas remain tolerant of legacy values; clients render malformed values using a
safe default and do not rewrite stored data automatically.

## Client Compatibility

Transparency is guaranteed only in updated Android and Web clients. Older clients
may ignore or misinterpret the alpha byte; no compatibility shim, forced update,
or data migration is included. Existing six-digit values continue to render as
opaque colors.

Picker edits remain drafts until the user applies them and then saves the parent
form. Cancel, Escape/Back, and outside dismissal discard the picker draft. A fully
transparent event color remains a selected custom color and is distinct from
disabling the custom-color option.