package xyz.stignarnia.uiSettings.sections.backup

import xyz.stignarnia.uiBase.utilities.events.Event

internal sealed class SettingsBackupUiEvent<T>(
  action: T,
) : Event<T>(action) {
  /** The server is on the local network and the app has not been allowed to reach it there. */
  data object RequestLocalNetworkAccess : SettingsBackupUiEvent<Unit>(Unit)
}
