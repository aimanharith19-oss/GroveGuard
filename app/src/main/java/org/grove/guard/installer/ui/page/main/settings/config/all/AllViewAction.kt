package org.grove.guard.installer.ui.page.main.settings.config.all

import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.config.DeletedConfigSnapshot
import org.grove.guard.installer.domain.settings.util.ConfigOrder

sealed interface AllViewAction {
    data object LoadData : AllViewAction
    data object UserReadScopeTips : AllViewAction
    data class ChangeDataConfigOrder(val configOrder: ConfigOrder) : AllViewAction
    data class DeleteDataConfig(val configModel: ConfigModel) : AllViewAction
    data class RestoreDataConfig(val snapshot: DeletedConfigSnapshot) : AllViewAction
    data class EditDataConfig(val configModel: ConfigModel) : AllViewAction
    data class ApplyConfig(val configModel: ConfigModel) : AllViewAction
}
