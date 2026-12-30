package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.*
import org.junit.Assert.*
import org.junit.Test

class EnterpriseTemplateCatalogTest {
    private val parent = EnterpriseTemplateFolder("root", null, "工程部")
    private val child = EnterpriseTemplateFolder("work", "root", "电力抢修")
    private fun template(id: String = "t", folder: String? = "work", enabled: Boolean = true, project: String = "p") =
        EnterpriseTemplateEntry(id, "现场记录", folder, setOf(project), enabled = enabled)

    @Test fun directoryIsOnlyOrganizationAndDoesNotGrantUnlistedTemplates() {
        val catalog = EnterpriseTemplateCatalog(listOf(parent, child), listOf(template()))
        assertEquals(listOf("t"), catalog.forProject("p").map { it.id })
        assertTrue(catalog.forProject("other-project").isEmpty())
        assertEquals(listOf(parent, child), catalog.folderPath("work"))
        assertEquals(2, catalog.foldersFor(catalog.forProject("p")).size)
        val noPermission = EnterpriseTemplateCatalog(listOf(parent, child), emptyList())
        assertTrue(noPermission.foldersFor(noPermission.forProject("p")).isEmpty())
    }

    @Test fun archiveDisableDeleteAndBrokenAncestorsFailClosed() {
        val catalog = EnterpriseTemplateCatalog(listOf(parent.copy(archived = true), child), listOf(template()))
        assertTrue(catalog.forProject("p").isEmpty())
        assertTrue(EnterpriseTemplateCatalog(listOf(parent, child), listOf(template(enabled = false))).forProject("p").isEmpty())
        assertTrue(EnterpriseTemplateCatalog(emptyList(), listOf(template())).forProject("p").isEmpty())
        assertTrue(EnterpriseTemplateCatalog(listOf(parent, child), listOf(template().copy(deleted = true))).forProject("p").isEmpty())
        assertTrue(EnterpriseTemplateCatalog(listOf(parent.copy(parentId = "work"), child), listOf(template())).forProject("p").isEmpty())
    }

    @Test fun legacyFlatPackageContinuesToWorkAndSearchFindsFolderAncestors() {
        val old = EnterpriseTemplateCatalog(emptyList(), listOf(template(folder = null)), hasFolderProtocol = false)
        assertEquals(1, old.forProject("p").size)
        val catalog = EnterpriseTemplateCatalog(listOf(parent, child), listOf(template()))
        assertEquals(1, catalog.search(catalog.forProject("p"), "工程部").size)
        assertEquals(1, catalog.search(catalog.forProject("p"), "抢修").size)
        assertTrue(catalog.search(catalog.forProject("p"), "不存在").isEmpty())
    }

    @Test fun refreshedPackageReflectsMovesAndDeletedAuthorizationWithoutStaleFolders() {
        val catalog = EnterpriseTemplateCatalog(listOf(parent, child), listOf(template()))
        val visible = catalog.forProject("p")
        assertEquals("root", catalog.folderPath(visible[0].folderId)!![0].id)
        val moved = EnterpriseTemplateCatalog(listOf(parent, child.copy(parentId = null)), listOf(template()))
        assertEquals(listOf("work"), moved.folderPath("work")!!.map { it.id })
        val removed = EnterpriseTemplateCatalog(listOf(parent, child), emptyList())
        assertTrue(removed.forProject("p").isEmpty())
        assertTrue(removed.foldersFor(removed.forProject("p")).isEmpty())
    }
}
