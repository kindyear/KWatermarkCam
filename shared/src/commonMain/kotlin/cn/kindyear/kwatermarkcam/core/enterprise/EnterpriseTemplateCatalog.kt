package cn.kindyear.kwatermarkcam.core.enterprise

/** Directory metadata is organizational; the server-filtered template set remains authoritative. */
data class EnterpriseTemplateFolder(
    val id: String,
    val parentId: String?,
    val name: String,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val deleted: Boolean = false,
)

data class EnterpriseTemplateEntry(
    val id: String,
    val name: String,
    val folderId: String?,
    val projectIds: Set<String>,
    val enabled: Boolean = true,
    val published: Boolean = true,
    val deleted: Boolean = false,
    val sortOrder: Int = 0,
)

class EnterpriseTemplateCatalog(
    val folders: List<EnterpriseTemplateFolder>,
    private val templates: List<EnterpriseTemplateEntry>,
    private val hasFolderProtocol: Boolean = true,
) {
    private val byId = folders.associateBy { it.id }

    /** Broken, cyclic, archived directory chains fail closed without recursive traversal. */
    fun folderPath(id: String?): List<EnterpriseTemplateFolder>? {
        if (id == null) return emptyList()
        val path = mutableListOf<EnterpriseTemplateFolder>()
        val seen = mutableSetOf<String>()
        var cursor: String? = id
        while (cursor != null) {
            if (!seen.add(cursor)) return null
            val node = byId[cursor] ?: return if (hasFolderProtocol) null else emptyList()
            if (node.archived || node.deleted) return null
            path.add(node)
            cursor = node.parentId
        }
        return path.asReversed()
    }

    fun forProject(projectId: String): List<EnterpriseTemplateEntry> = templates
        .filter { it.enabled && it.published && !it.deleted && projectId in it.projectIds && folderPath(it.folderId) != null }
        .sortedWith(compareBy<EnterpriseTemplateEntry> { it.sortOrder }.thenBy { it.name }.thenBy { it.id })

    fun foldersFor(visible: List<EnterpriseTemplateEntry>): List<EnterpriseTemplateFolder> {
        val ids = visible.flatMap { folderPath(it.folderId).orEmpty() }.map { it.id }.toSet()
        return folders.filter { it.id in ids }.sortedWith(compareBy<EnterpriseTemplateFolder> { it.sortOrder }.thenBy { it.name })
    }

    fun search(visible: List<EnterpriseTemplateEntry>, query: String): List<EnterpriseTemplateEntry> {
        val text = query.trim()
        if (text.isEmpty()) return visible
        return visible.filter { it.name.contains(text, ignoreCase = true) || folderPath(it.folderId).orEmpty().any { f -> f.name.contains(text, ignoreCase = true) } }
    }
}
