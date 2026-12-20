package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.backup.Backup
import io.github.mirageyep.personalagent.domain.backup.BackupMerge
import io.github.mirageyep.personalagent.domain.backup.StoredData
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import org.junit.Test

class ToolCatalogTest {
    @Test
    fun `names are unique, valid and in offering order`() {
        val names = ToolCatalog.all.keys.toList()
        assertThat(names).containsNoDuplicates()
        assertThat(names).isEqualTo(CodingTools.names + EverydayTools.names)
        names.forEach { assertThat(it).matches("^[a-z_]{1,64}$") }
        ToolCatalog.all.forEach { (name, info) -> assertThat(info.name).isEqualTo(name) }
    }

    @Test
    fun `coding tools keep their defaults and everyday tools that change only Cupcake's data run`() {
        CodingTools.kinds.forEach { (name, kind) ->
            assertThat(ToolCatalog.kind(name)).isEqualTo(kind)
            assertThat(ToolCatalog.defaultPolicy(name)).isEqualTo(CodingTools.defaultPolicy(kind))
        }
        val everyday = EverydayTools.names.associateWith {
            ToolCatalog.all.getValue(it).let { i ->
                i.kind to
                    i.defaultPolicy
            }
        }
        assertThat(everyday)
            .containsExactly(
                EverydayTools.GET_TIME, ToolKind.READ to ToolPolicy.AUTO,
                EverydayTools.WEB_FETCH, ToolKind.READ to ToolPolicy.ASK,
                EverydayTools.SEARCH_NOTES, ToolKind.READ to ToolPolicy.AUTO,
                EverydayTools.SAVE_NOTE, ToolKind.WRITE to ToolPolicy.AUTO,
                EverydayTools.CREATE_REMINDER, ToolKind.WRITE to ToolPolicy.AUTO,
                EverydayTools.REMEMBER, ToolKind.WRITE to ToolPolicy.AUTO
            )
    }

    @Test
    fun `policy follows the settings, then the default, and unknown tools are off`() {
        val s = AppSettings(toolPolicies = mapOf(EverydayTools.WEB_FETCH to ToolPolicy.AUTO))
        assertThat(ToolCatalog.policy(s, EverydayTools.WEB_FETCH)).isEqualTo(ToolPolicy.AUTO)
        assertThat(ToolCatalog.policy(s, EverydayTools.SAVE_NOTE)).isEqualTo(ToolPolicy.AUTO)
        assertThat(ToolCatalog.policy(s, CodingTools.RUN_SHELL)).isEqualTo(ToolPolicy.ASK)
        assertThat(ToolCatalog.policy(s, "format_disk")).isEqualTo(ToolPolicy.OFF)
        assertThat(ToolCatalog.kind("format_disk")).isNull()
        assertThat(ToolCatalog.kind(null)).isNull()
    }

    @Test
    fun `an imported file never makes a tool more permissive than its default`() {
        val file =
            Backup(
                exportedAt = "",
                appVersion = "",
                settings =
                    AppSettings(
                        toolPolicies =
                            mapOf(
                                EverydayTools.WEB_FETCH to ToolPolicy.AUTO,
                                EverydayTools.SAVE_NOTE to ToolPolicy.AUTO,
                                EverydayTools.REMEMBER to ToolPolicy.OFF,
                                EverydayTools.GET_TIME to ToolPolicy.ASK,
                                CodingTools.EDIT_FILE to ToolPolicy.AUTO,
                                "format_disk" to ToolPolicy.AUTO
                            )
                    )
            )
        assertThat(BackupMerge.plan(file, StoredData(), now = 0).settings.toolPolicies)
            .containsExactly(
                EverydayTools.WEB_FETCH, ToolPolicy.ASK,
                EverydayTools.SAVE_NOTE, ToolPolicy.AUTO,
                EverydayTools.REMEMBER, ToolPolicy.OFF,
                EverydayTools.GET_TIME, ToolPolicy.ASK,
                CodingTools.EDIT_FILE, ToolPolicy.ASK
            )
    }
}
