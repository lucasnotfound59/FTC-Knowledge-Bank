package org.ftckb.intellij

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.ftckb.agent.AgentAnswer
import org.ftckb.agent.AgentMode
import org.ftckb.agent.AskResult
import org.ftckb.agent.CitationValidationException
import org.ftckb.agent.EditResult
import org.ftckb.agent.RejectedResult
import org.ftckb.agent.edit.EditGateException
import org.ftckb.agent.edit.EditReport
import org.ftckb.knowledge.KnowledgeWorkspace
import org.ftckb.domain.RuleContext
import org.ftckb.session.AskChatSessionException
import org.ftckb.model.ModelProviderException
import org.ftckb.model.openai.ProviderFactory
import org.ftckb.session.SessionAssemblyException
import org.ftckb.session.SessionRuntime

internal sealed interface SubmitOutcome {
    data class Answered(val answer:AgentAnswer):SubmitOutcome
    data class Edited(val report:EditReport,val checks:ProjectChecks):SubmitOutcome
    data class Failed(val code:String,val message:String):SubmitOutcome
}

/** Owns the SessionRuntime, the serial executor, configuration state, and
 * credential lookups (env var -> PasswordSafe -> one-time prompt). */
class FtckbService(private val project:Project):Disposable {
    private val executor:ExecutorService=Executors.newSingleThreadExecutor()
    private val settings get() = FtckbSettings.of(project)
    @Volatile private var runtime:SessionRuntime?=null

    private fun configure(state:FtckbSettingsState):String? {
        return try {
            val profiles=state.validatedProfiles()
            val root=project.basePath?.let(Path::of) ?: return "无法读取当前项目路径"
            val knowledge=if (state.knowledgePath.isBlank()) KnowledgeResources.extractOrDefault()
                else Path.of(state.knowledgePath)
            val snapshot=KnowledgeWorkspace(knowledge).snapshot()
            if (!snapshot.valid || snapshot.rules.isEmpty()) return "知识库无效或没有规则，请检查设置"
            val current=runtime
            if (current==null || state.configPath.trim()!=settings.snapshot().configPath) {
                if (current!=null &&
                    (current.currentMode()==AgentMode.EDIT || current.hasEditChanges())
                ) return "配置切换需要 Ask 模式且没有未处理的 Agent 改动"
                runtime=SessionRuntime(
                    Path.of(state.configPath.ifBlank { defaultConfigPath() }),
                    { name -> resolveSecret(name) ?: promptAndStoreSecret(name) },
                    { profile,resolver -> ProviderFactory.create(profile,resolver) },
                    { Path.of(System.getProperty("user.home"),".ftckb","sessions") },
                    { index -> { paths -> index.refresh(paths) } },
                    root,knowledge,state.team.trim(),state.season.trim(),state.provider.trim(),profiles
                )
            } else {
                current.reconfigureSettings(profiles,knowledge,state.team.trim(),state.season.trim(),state.provider.trim())
            }
            settings.apply(state)
            null
        } catch (failure:SessionAssemblyException) {
            failure.message ?: "无法初始化会话"
        } catch (failure:IllegalArgumentException) {
            failure.message ?: "请检查项目设置"
        } catch (failure:Exception) {
            "加载知识库或项目配置失败（${failure.javaClass.simpleName}）"
        }
    }

    fun configureAsync(state:FtckbSettingsState=settings.snapshot(),onDone:(String?)->Unit) {
        executor.submit {
            val error=configure(state)
            ApplicationManager.getApplication().invokeLater { onDone(error) }
        }
    }

    fun isReady()=runtime!=null

    internal fun submit(message:String,onDone:(SubmitOutcome)->Unit) {
        executor.submit {
            val active=runtime
            val outcome=when {
                active==null -> SubmitOutcome.Failed("configure","会话未初始化，请先检查设置与密钥")
                else -> try {
                    val knowledge=active.currentKnowledgeRoot()
                    if (settings.snapshot().knowledgePath.isBlank() && KnowledgeResources.extractOrDefault()!=knowledge) {
                        SubmitOutcome.Failed("knowledge","内置知识缓存已变化，请重新确认设置")
                    } else when (val result=active.submit(message)) {
                        is AskResult -> SubmitOutcome.Answered(result.answer)
                        is EditResult -> SubmitOutcome.Edited(result.report,ProjectChecks.run(
                            active.repositoryRoot,knowledge,RuleContext(active.team,active.season,active.ruleProfiles)
                        ))
                        is RejectedResult -> SubmitOutcome.Failed("refused",result.message)
                    }
                } catch (failure:EditGateException) {
                    val notices=failure.notices.joinToString("\n") { it.describe() }
                    SubmitOutcome.Failed(failure.code,active.redact("写入前检查未通过\n$notices"))
                } catch (_:ModelProviderException) {
                    SubmitOutcome.Failed("provider","模型请求失败")
                } catch (_:CitationValidationException) {
                    SubmitOutcome.Failed("citation","引用校验失败")
                } catch (_:AskChatSessionException.KnowledgeRead) {
                    SubmitOutcome.Failed("knowledge","知识库不可用，请检查本次配置和裁决")
                } catch (_:AskChatSessionException.RepositoryRead) {
                    SubmitOutcome.Failed("repository","当前项目不是可读的 FTC 仓库")
                } catch (_:Exception) {
                    SubmitOutcome.Failed("internal","请求未能完成，请检查项目改动")
                }
            }
            ApplicationManager.getApplication().invokeLater { onDone(outcome) }
        }
    }

    fun clearConversation(onDone:(String?)->Unit) {
        executor.submit {
            val error=runCatching { runtime?.clearConversation() }.exceptionOrNull()
            ApplicationManager.getApplication().invokeLater {
                onDone(if (error==null) null else "清空对话失败")
            }
        }
    }

    fun saveSession(onDone:(String?)->Unit) {
        executor.submit {
            val error=sessionSave()
            ApplicationManager.getApplication().invokeLater { onDone(error) }
        }
    }

    private fun sessionSave():String? {
        val active=runtime ?: return "会话未初始化"
        return try {
            active.session().save(null)
            null
        } catch (failure:Exception) {
            failure.message ?: "保存失败"
        }
    }

    fun settingsSnapshot():FtckbSettingsState=settings.snapshot()

    fun statusText():String {
        val state=settings.snapshot()
        val active=runtime
        return if (active==null) "请打开设置，确认队号、赛季和 Profile"
        else "队伍${state.team} · ${state.season} · ${state.provider} · 规则=${active.ruleProfiles.sorted().joinToString().ifEmpty { "generic" }} · 模式=${active.currentMode().name.lowercase()}"
    }

    fun setMode(mode:AgentMode,onDone:(String?)->Unit) {
        executor.submit {
            val active=runtime
            val error=if (active==null) "会话未初始化" else try {
                active.controller().setMode(mode)?.message
            } catch (_:Exception) {
                "无法切换模式，请检查 Git 工作区和当前分支"
            }
            ApplicationManager.getApplication().invokeLater { onDone(error) }
        }
    }

    fun undo(onDone:(String?)->Unit) { executor.submit {
        val message=runCatching {
            val result=runtime?.restore(undo=true)
            when (result) {
                is org.ftckb.agent.RejectedResult -> result.message
                is org.ftckb.agent.HistoryAppliedResult ->
                    if (result.result.succeeded) null
                    else "冲突，未覆盖文件：${result.result.conflicts.sorted().joinToString()}"
                null -> "会话未初始化"
            }
        }.getOrElse { "undo 请求未能完成" }
        ApplicationManager.getApplication().invokeLater { onDone(message) }
    } }

    fun discard(onDone:(String?)->Unit) { executor.submit {
        val message=runCatching {
            val result=runtime?.restore(undo=false)
            when (result) {
                is org.ftckb.agent.RejectedResult -> result.message
                is org.ftckb.agent.HistoryAppliedResult ->
                    if (result.result.succeeded) null
                    else "冲突，未覆盖文件：${result.result.conflicts.sorted().joinToString()}"
                null -> "会话未初始化"
            }
        }.getOrElse { "discard 请求未能完成" }
        ApplicationManager.getApplication().invokeLater { onDone(message) }
    } }

    fun changedFiles():List<String> =runtime?.controller()?.changes()?.map { it.path }?.sorted().orEmpty()

    fun fileChange(file:String):Pair<String?,String?>? {
        val change=runtime?.controller()?.changes()?.firstOrNull { it.path==file } ?: return null
        return change.before to change.after
    }

    private fun resolveSecret(name:String):String? {
        System.getenv(name)?.takeIf(String::isNotBlank)?.let { return it }
        PasswordSafe.instance.getPassword(credentialAttributes(name))?.takeIf(String::isNotBlank)?.let { return it }
        return null
    }

    private fun promptAndStoreSecret(name:String):String? {
        var value:String?=null
        ApplicationManager.getApplication().invokeAndWait {
            value=Messages.showPasswordDialog(
                project,"请输入 $name，密钥交由 IDE PasswordSafe 管理。","FTC 知识库 API Key",null
            )
        }
        return value?.takeIf(String::isNotBlank)?.also {
            PasswordSafe.instance.setPassword(credentialAttributes(name),it)
        }
    }

    private fun defaultConfigPath():String=Path.of(System.getProperty("user.home"),".ftckb","config.yaml").toString()

    private fun credentialAttributes(secretName:String)=CredentialAttributes("ftckb-as:"+secretName)

    override fun dispose() {
        executor.shutdownNow()
    }

    companion object {
        fun of(project:Project):FtckbService=project.getService(FtckbService::class.java)
    }
}
