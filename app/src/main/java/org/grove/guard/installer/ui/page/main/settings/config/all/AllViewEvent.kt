package org.grove.guard.installer.ui.page.main.settings.config.all

import org.grove.guard.installer.domain.settings.model.config.DeletedConfigSnapshot

sealed interface AllViewEvent {
    data class DeletedConfig(val snapshot: DeletedConfigSnapshot) : AllViewEvent

    // Event to trigger navigation to the edit page
    data class NavigateToEditConfig(val id: Long) : AllViewEvent

    // Event to trigger navigation to the apply page
    data class NavigateToApplyConfig(val id: Long) : AllViewEvent
}
