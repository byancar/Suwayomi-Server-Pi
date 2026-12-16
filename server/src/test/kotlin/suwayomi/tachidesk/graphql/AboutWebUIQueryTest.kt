package suwayomi.tachidesk.graphql

import suwayomi.tachidesk.graphql.types.WebUIChannel
import suwayomi.tachidesk.graphql.types.WebUIFlavor
import suwayomi.tachidesk.server.ApplicationDirs
import suwayomi.tachidesk.server.generated.BuildConfig
import suwayomi.tachidesk.server.serverConfig
import suwayomi.tachidesk.test.GraphQLTest
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class AboutWebUIQueryTest : GraphQLTest() {
    @Test
    fun disabledWebUIWithoutLocalVersionDoesNotFailServerInfoQuery() {
        withWebUIVersion(enabled = false, revision = null) {
            val response = graphql(SERVER_INFO_QUERY)

            response.assertNoErrors()
            assertNotNull(response.dataPath("aboutServer", "name"))
            assertEquals("r-1", response.dataPath("aboutWebUI", "tag"))
        }
    }

    @Test
    fun enabledWebUIWithoutLocalVersionStillReportsAnError() {
        withWebUIVersion(enabled = true, revision = null) {
            graphql(SERVER_INFO_QUERY).assertHasError()
        }
    }

    @Test
    fun localVersionIsPreservedWhetherWebUIIsEnabledOrDisabled() {
        for (enabled in listOf(false, true)) {
            withWebUIVersion(enabled = enabled, revision = "r1234\n") {
                val response = graphql(SERVER_INFO_QUERY)

                response.assertNoErrors()
                assertNotNull(response.dataPath("aboutServer", "name"))
                assertEquals("r1234", response.dataPath("aboutWebUI", "tag"))
            }
        }
    }

    @Test
    fun customUpdatesStayLocalAndBundledWebUIStillChecksVersions() {
        val flavor = serverConfig.webUIFlavor.value
        val channel = serverConfig.webUIChannel.value
        val query = "query { checkForWebUIUpdate { tag updateAvailable } }"
        try {
            withWebUIVersion(enabled = true, revision = "r1234") {
                serverConfig.webUIFlavor.value = WebUIFlavor.CUSTOM
                serverConfig.webUIChannel.value = WebUIChannel.PREVIEW
                val custom = graphql(query)
                custom.assertNoErrors()
                assertEquals("r1234", custom.dataPath("checkForWebUIUpdate", "tag"))
                assertEquals(false, custom.dataPath("checkForWebUIUpdate", "updateAvailable"))

                val mutation = graphql("mutation { updateWebUI(input: {}) { updateStatus { state } } }")
                mutation.assertNoErrors()
                assertEquals("IDLE", mutation.dataPath("updateWebUI", "updateStatus", "state"))

                serverConfig.webUIChannel.value = WebUIChannel.BUNDLED
                serverConfig.webUIFlavor.value = WebUIFlavor.WEBUI
                val bundled = graphql(query)
                bundled.assertNoErrors()
                assertEquals(BuildConfig.WEBUI_TAG, bundled.dataPath("checkForWebUIUpdate", "tag"))
                assertEquals(BuildConfig.WEBUI_TAG != "r1234", bundled.dataPath("checkForWebUIUpdate", "updateAvailable"))
            }
        } finally {
            serverConfig.webUIFlavor.value = flavor
            serverConfig.webUIChannel.value = channel
        }
    }

    private fun withWebUIVersion(
        enabled: Boolean,
        revision: String?,
        block: () -> Unit,
    ) {
        val originalEnabled = serverConfig.webUIEnabled.value
        val revisionFile = File(Injekt.get<ApplicationDirs>().webUIRoot, "revision")
        val originalRevision = revisionFile.takeIf { it.isFile }?.readBytes()

        try {
            if (revision == null) {
                check(!revisionFile.exists() || revisionFile.delete())
            } else {
                revisionFile.parentFile.mkdirs()
                revisionFile.writeText(revision)
            }

            serverConfig.webUIEnabled.value = enabled
            block()
        } finally {
            serverConfig.webUIEnabled.value = originalEnabled
            if (originalRevision != null) {
                revisionFile.writeBytes(originalRevision)
            } else {
                check(!revisionFile.exists() || revisionFile.delete())
            }
        }
    }

    companion object {
        private val SERVER_INFO_QUERY =
            """
            query {
                aboutServer {
                    name
                }
                aboutWebUI {
                    tag
                }
            }
            """.trimIndent()
    }
}
