# TimeLeaf

Domain terms for calendars, dates, people, and participation in calendar events.

## Language

**Calendar Color (Kalenderfarbe)**:
A color associated with a calendar that visually identifies that calendar and
its events. An event's individual label color does not change this association.

**Task Calendar Filter (Aufgaben-Kalenderfilter)**:
A task-list filter that includes tasks belonging to one or more selected calendars.
“All calendars” includes calendars added later; selecting every currently available
calendar remains an explicit selection.

**Calendar View Mode (Kalenderansicht)**:
The time scale at which the calendar is displayed: month, week, or day. It is
distinct from the displayed date, which determines which month, week, or day is shown.
_Avoid_: Ansichtsmodus, view type

**Monats-Termindichte**:
The number of event rows that fit per day in the month view and month widgets.
_Avoid_: Termindichte im Monat.

**Notification (Benachrichtigung)**:
A user-specific message about an activity or an upcoming event, independent of
how it is delivered.

**Calendar Reminder Default (Kalender-Erinnerungsstandard)**:
A calendar-level reminder setting used by events that follow their calendar's
default. Changes to the default also apply to those events.

**Event Reminder Default (Termin-Erinnerungsvorgabe)**:
An event's reminder setting shared as the starting point for each person. It
may follow the calendar reminder default, disable reminders, or specify times.

**Personal Reminder Override (Persönliche Erinnerungsabweichung)**:
A person's reminder setting for an event that replaces its event reminder
default for that person. Removing it restores the current event reminder default.

**Push Notification Preference (Push-Benachrichtigungspräferenz)**:
A category-specific, user-specific decision about whether a notification may be
delivered as a push notification. It does not remove the notification from the
in-app notification history.

**Notification Inbox (Benachrichtigungs-Posteingang)**:
The in-app collection of a user's notifications, where each notification can be
reviewed and marked read or unread.

**Unavailable Calendar Invitation (Nicht mehr verfügbare Kalendereinladung)**:
A calendar invitation that is no longer pending because it has been accepted,
declined, withdrawn, or is otherwise no longer reachable.
_Avoid_: expired calendar invitation (abgelaufene Kalendereinladung), unless a
time-based expiry is explicitly defined.

**Calendar Memo (Kalendernotiz)**:
An unscheduled note associated with a calendar and visible to its accepted members.

**Calendar Refresh (Kalenderaktualisierung)**:
A request to retrieve current server data for a selected calendar date range. It does not by itself mean that other app data or pending local changes have synchronized.

**App Synchronization (App-Synchronisierung)**:
The process of reconciling local changes with server changes across the app's data. It is broader than refreshing the currently displayed calendar range.

**Account Profile Picture (Konto-Profilbild)**:
An image associated with an authenticated user account and used to visually represent that account to people who have permission to see it.
_Avoid_: A managed person's profile picture, which represents a person profile without an account.

**Event Label Color (Individuelle Terminfarbe)**:
An optional color assigned to an individual event for visual distinction. It
does not change which calendar the event belongs to.

**Event Participant (Beteiligte Person)**:
A person assigned to an event, independently of whether their response is pending, accepted, or declined. Calendar membership alone does not make someone an event participant.

**Calendar Item Preview (Kalendereintragsvorschau)**:
A read-only, temporary view of one calendar item and its key details, shown on request from a calendar display. A calendar item may be an event, task, or public holiday; its preview is distinct from its detail or editing screen.

**Event Preview (Terminvorschau)**:
A read-only, temporary view of one event's complete title and key details, shown on request from a calendar display where the event's title may be truncated. It is not the event detail view and does not allow editing.

**Private Event Note (Private Terminnotiz)**:
A note associated with one event and visible only to the individual user for whom it is stored. It is distinct from a calendar memo.

**Event Comment (Termin-Kommentar)**:
An entry in an event's discussion, distinct from a calendar memo or a private event note.
_Avoid_: message (ambiguous)

**Offline Attachment Copy (Offline-Kopie eines Anhangs)**:
A separately saved copy of an event attachment on a device for access without a server connection. Removing the offline copy does not remove the event attachment from the server.

**Offline Access (Offline-Zugriff)**:
The ability to view previously synchronized data and record changes for later synchronization while the server is unreachable. Offline access is distinct from signing in to or validating an account with the server.

**Optional Participant (Optionale beteiligte Person)**:
An event participant whose participation is not required. Optionality is separate from the participant's response status.

**Response Status (Teilnahmestatus)**:
A participant's pending response, acceptance, or decline of an event. This does not determine whether their participation is optional or required.

**Reaction (Reaktion)**:
An emoji signal that a person adds to an event or comment. The person can remove their own reaction, and multiple people may use the same emoji.

**Recurring Event Series (Serienterminserie)**:
A recurring event definition that establishes a pattern for its dated event occurrences.
_Avoid_: Serientermin when the series and an individual occurrence need to be distinguished.

**Event Occurrence (Termin-Vorkommen)**:
A single dated instance in a recurring event series.

**Individually Edited Occurrence (Individuell bearbeitetes Termin-Vorkommen)**:
An event occurrence with changes made specifically to that occurrence rather than to the whole series.

**Event Edit Scope (Bearbeitungsumfang)**:
The selection of which occurrence or occurrences in a recurring event series an edit applies to: one occurrence, that occurrence and later ones, or the entire series.

**Sync Conflict (Synchronisierungskonflikt)**:
Concurrent changes to an event or a task conflict when they cannot be combined without losing or contradicting an intended change. Changes to independent fields can be combined. Changes with the same outcome, such as both sides deleting the item or setting identical values, are not a conflict. For a calendar memo, any concurrent change resulting in different memo text, including a delete against a text change, is a conflict; memo text is never merged. Comments and reactions are independent actions and never part of a sync conflict.
_Avoid_: Event Conflict (Terminkonflikt) for anything other than a sync conflict on an event

**Public Holiday (Gesetzlicher Feiertag)**:
A date designated by law as a public holiday in a jurisdiction. Its applicability may vary by jurisdiction.
_Avoid_: Holiday (ambiguous), school holiday

**Public Holiday Calendar (Feiertagskalender)**:
An integrated, non-editable collection of public holidays shown alongside calendar events. It is not a shared or user-managed calendar.

**Public Holiday State Selection (Feiertags-Bundeslandauswahl)**:
A set of German federal states whose state-specific public holidays should be
included in a user's public holiday calendar. An empty selection means
nationwide public holidays only; it does not mean all states.
