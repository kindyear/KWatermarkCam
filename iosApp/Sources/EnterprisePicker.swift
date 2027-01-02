import SwiftUI
import WatermarkShared

extension EnterpriseTemplateCatalog {
    static func make(_ config: Object) -> EnterpriseTemplateCatalog {
        func optional(_ id: String) -> String? { id.isEmpty ? nil : id }
        let modern = config["templateFolders"] != nil
        let folders = config.list("templateFolders").map { f in
            EnterpriseTemplateFolder(
                id: f.text("id"), parentId: optional(f.text("parentId")), name: f.text("name"),
                sortOrder: (f["sortOrder"] as? NSNumber)?.int32Value ?? 0,
                archived: f["archived"] as? Bool == true, deleted: !f.text("deletedAt").isEmpty)
        }
        let templates = config.list("templates").map { t in
            EnterpriseTemplateEntry(
                id: t.text("id"), name: t.text("name"), folderId: modern ? optional(t.text("folderId")) : nil,
                projectIds: Set(t["projectIds"] as? [String] ?? []), enabled: t["enabled"] as? Bool != false,
                published: ["published", ""].contains(t.text("status")),
                deleted: !t.text("deletedAt").isEmpty,
                sortOrder: (t["sortOrder"] as? NSNumber)?.int32Value ?? 0)
        }
        return EnterpriseTemplateCatalog(folders: folders, templates: templates, hasFolderProtocol: modern)
    }
}
struct EnterprisePicker: View {
    @ObservedObject var store: EnterpriseStore
    let choose: (String) -> Void
    @Environment(\.dismiss) var dismiss
    @State private var folder: String?
    @State private var query = ""
    var body: some View {
        let catalog = store.catalog
        let path = catalog.folderPath(id: folder) ?? []
        let visible = store.visible
        let folders = catalog.foldersFor(visible: visible).filter {
            query.isEmpty ? $0.parentId == folder : $0.name.localizedCaseInsensitiveContains(query)
        }
        let matches =
            query.isEmpty
            ? visible.filter { $0.folderId == folder } : catalog.search(visible: visible, query: query)
        NavigationStack {
            List {
                Button {
                    folder = path.last?.parentId
                    query = ""
                } label: {
                    Label(
                        (["全部水印"] + path.map(\.name)).joined(separator: " / "),
                        systemImage: folder == nil ? "folder" : "arrow.up")
                }.disabled(folder == nil && query.isEmpty)
                ForEach(folders, id: \.id) { f in
                    Button {
                        folder = f.id
                        query = ""
                    } label: {
                        JournalRow("folder", f.name)
                    }
                }
                ForEach(matches, id: \.id) { entry in
                    Button {
                        choose(entry.id)
                        dismiss()
                    } label: {
                        JournalRow(
                            entry.id == store.templateID ? "checkmark.circle.fill" : "square.3.layers.3d",
                            entry.name,
                            (catalog.folderPath(id: entry.folderId) ?? []).map(\.name).joined(
                                separator: " / "))
                    }
                }
                if matches.isEmpty && folders.isEmpty { Text("没有匹配的水印") }
            }.searchable(text: $query, prompt: "搜索水印或文件夹").navigationTitle("选择企业水印")
                .navigationBarTitleDisplayMode(.inline).toolbar { Button("取消") { dismiss() } }
        }.tint(.primary).onAppear { folder = visible.first { $0.id == store.templateID }?.folderId }
            .onChange(of: store.templateID) { _, _ in
                if store.catalog.folderPath(id: folder) == nil { folder = nil }
            }
    }
}
