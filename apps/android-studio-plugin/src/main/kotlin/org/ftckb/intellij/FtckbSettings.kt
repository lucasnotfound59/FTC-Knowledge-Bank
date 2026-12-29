package org.ftckb.intellij

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import org.ftckb.domain.RuleIdentity

class FtckbSettingsState {
    var ruleProfile=""
    var team=""
    var season=""
    var provider="deepseek"
    var configPath=""
    var knowledgePath=""

    fun validatedProfiles():Set<String> {
        require(RuleIdentity.isCanonicalTeam(team.trim())) { "请在设置中填写实际队号（纯数字）" }
        require(RuleIdentity.isCanonicalSeason(season.trim())) { "请在设置中填写相邻年份的赛季（YYYY-YYYY）" }
        require(ruleProfile.isNotBlank()) { "请在设置中明确选择规则 Profile" }
        require(provider.isNotBlank()) { "请在设置中填写 Provider 名称" }
        return selectedRuleProfiles(ruleProfile)
    }
}

fun selectedRuleProfiles(value:String):Set<String> =when (val text=value.trim()) {
    "generic" -> emptySet()
    "" -> org.ftckb.domain.RuleProfiles.normalize(null)
    else -> org.ftckb.domain.RuleProfiles.normalize(setOf(text))
}

@State(name="FtckbSettings",storages=[Storage("ftckb-as.xml")])
@Service(Service.Level.PROJECT)
class FtckbSettings(private val project:Project):PersistentStateComponent<FtckbSettingsState> {
    private var state=FtckbSettingsState()

    override fun getState():FtckbSettingsState =state
    override fun loadState(value:FtckbSettingsState) { state=value }

    fun snapshot():FtckbSettingsState=FtckbSettingsState().also { copy ->
        copy.ruleProfile=state.ruleProfile
        copy.team=state.team
        copy.season=state.season
        copy.provider=state.provider
        copy.configPath=state.configPath
        copy.knowledgePath=state.knowledgePath
    }

    fun apply(value:FtckbSettingsState) {
        value.validatedProfiles()
        state.ruleProfile=value.ruleProfile.trim()
        state.team=value.team.trim()
        state.season=value.season.trim()
        state.provider=value.provider.trim()
        state.configPath=value.configPath.trim()
        state.knowledgePath=value.knowledgePath.trim()
    }

    companion object {
        fun of(project:Project):FtckbSettings=project.getService(FtckbSettings::class.java)
    }
}
