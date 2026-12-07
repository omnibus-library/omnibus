# Spec Delta

## MODIFIED Requirements

### Requirement: No activity
When the chart is shown and no day in it has any reading or listening, the chart MUST show every square empty, and MUST show the text "No reading or listening in the last 26 weeks." below it. The text MUST NOT appear otherwise.

#### Scenario: Only older activity
- **WHEN** the reader's only reading was 200 days ago
- **THEN** the card shows an empty grid, the legend and "No reading or listening in the last 26 weeks."

#### Scenario: New reader
- **WHEN** a reader who has never read or listened opens the Stats tab
- **THEN** the chart isn't shown, because the page shows its new-reader state instead

## REMOVED Requirements

### Requirement: Loading
**Reason**: Loading now covers every section of the page, so `stats-page` owns it, and it draws placeholders instead of a spinner.
**Migration**: See the "Loading" requirement in `stats-page`.

### Requirement: Load failure with nothing to show
**Reason**: Load failures now cover every section of the page, so `stats-page` owns them.
**Migration**: See the "Load failure with nothing to show" requirement in `stats-page`, which keeps the same headings, messages and "Try again".

### Requirement: Reloading
**Reason**: Reloading now covers every section of the page, so `stats-page` owns it.
**Migration**: See the "Reloading" requirement in `stats-page`, which keeps the same rules for the whole page.

### Requirement: Saved activity
**Reason**: Stats are no longer kept on the device, so the chart isn't shown offline.
**Migration**: See the "No saved stats" requirement in `stats-page`. The `reading_activity` table is dropped.

### Requirement: Saved activity belongs to one account
**Reason**: Nothing is saved any more, so there is nothing to keep apart per account.
**Migration**: None. The `reading_activity` table is dropped.
