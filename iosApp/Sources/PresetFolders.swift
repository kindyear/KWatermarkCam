import SwiftUI
import WatermarkShared

struct PresetDirectory: Codable, Identifiable {
    var id = UUID()
    var name: String
    var parent: UUID?
}

extension PersonalLibrary {
    var directories: [PresetDirectory] { folders ?? [] }

    func path(_ id: UUID?) -> String {
        var parts = [String]()
        var current = id
        var visited = Set<UUID>()
        while let key = current, visited.insert(key).inserted,
            let folder = directories.first(where: { $0.id == key })
        {
            parts.insert(folder.name, at: 0)
            current = folder.parent
        }
        return parts.isEmpty ? "全部预设" : parts.joined(separator: " / ")
    }

    func uniqueName(_ proposed: String, parent: UUID?, skipping: UUID? = nil) -> String {
        let existing = Set(directories.filter { $0.parent == parent && $0.id != skipping }.map(\.name))
        var name = proposed
        var suffix = 2
        while existing.contains(name) {
            name = "\(proposed) (\(suffix))"
            suffix += 1
        }
        return name
    }

    mutating func removeFolder(_ folder: PresetDirectory) {
        folders = directories.filter { $0.id != folder.id }
        for child in directories.filter({ $0.parent == folder.id }) {
            let label = uniqueName(child.name, parent: folder.parent)
            if let i = directories.firstIndex(where: { $0.id == child.id }) {
                folders?[i].name = label
                folders?[i].parent = folder.parent
            }
        }
        for i in presets.indices where presets[i].folder == folder.id { presets[i].folder = folder.parent }
    }

    mutating func moveFolder(_ id: UUID, to parent: UUID?) {
        var cursor = parent
        var seen: Set<UUID> = [id]
        while let key = cursor {
            guard seen.insert(key).inserted, let directory = directories.first(where: { $0.id == key }) else {
                return
            }
            cursor = directory.parent
        }
        guard let index = directories.firstIndex(where: { $0.id == id }) else { return }
        let name = uniqueName(directories[index].name, parent: parent, skipping: id)
        folders?[index].parent = parent
        folders?[index].name = name
    }
}

struct PresetFolders: View {
    @Binding var library: PersonalLibrary
    @Environment(\.dismiss) private var dismiss
    @State private var editMode = EditMode.inactive
    @State private var directory: UUID?
    @State private var search = ""
    @State private var name = ""
    @State private var renaming: PresetDirectory?
    @State private var naming = false
    @State private var deleting: PresetDirectory?
    @State private var renameID: UUID?
    @State private var editing: UUID?
    @State private var removing: PersonalPreset?

    private var visible: [PersonalPreset] {
        library.presets.filter { preset in
            search.isEmpty
                ? preset.folder == directory
                : (library.path(preset.folder) + " / " + preset.title).localizedCaseInsensitiveContains(
                    search)
        }.sorted { $0.pinned == true && $1.pinned != true }
    }

    @ViewBuilder private func destinations(_ action: @escaping (UUID?) -> Void) -> some View {
        Button("根目录") { action(nil) }
        ForEach(library.directories) { f in Button(library.path(f.id)) { action(f.id) } }
    }

    var body: some View {
        List {
            if let folder = library.directories.first(where: { $0.id == directory }) {
                Button("上一级", systemImage: "chevron.left") { directory = folder.parent }
            }
            if search.isEmpty {
                Section("文件夹") {
                    ForEach(library.directories.filter { $0.parent == directory }) { folder in
                        HStack {
                            Button(folder.name, systemImage: "folder") { directory = folder.id }.buttonStyle(
                                .plain)
                            Spacer()
                            Menu {
                                Button("重命名") {
                                    renaming = folder
                                    name = folder.name
                                    naming = true
                                }
                                Menu("移动到") { destinations { library.moveFolder(folder.id, to: $0) } }
                                Button("删除文件夹", role: .destructive) { deleting = folder }
                            } label: {
                                Image(systemName: "ellipsis.circle").padding(6)
                            }
                        }
                    }
                    Button("新建文件夹", systemImage: "folder.badge.plus") {
                        renaming = nil
                        name = ""
                        naming = true
                    }
                }
            }
            Section("预设") {
                ForEach(visible) { preset in
                    HStack {
                        Button {
                            library.selected = preset.id
                            dismiss()
                        } label: {
                            VStack(alignment: .leading) {
                                Text((preset.pinned == true ? "★ " : "") + preset.title)
                                Text(library.path(preset.folder)).font(.caption).foregroundStyle(.secondary)
                            }
                        }.buttonStyle(.plain)
                        Spacer()
                        if preset.id == library.selected { Image(systemName: "checkmark") }
                        Menu {
                            Button("重命名") {
                                name = preset.title
                                renameID = preset.id
                            }
                            Button("编辑预设") { editing = preset.id }
                            Button("复制") {
                                var copy = preset
                                copy.id = UUID()
                                copy.title += " 副本"
                                library.presets.append(copy)
                            }
                            Button(preset.pinned == true ? "取消置顶" : "置顶") {
                                if let i = library.presets.firstIndex(where: { $0.id == preset.id }) {
                                    library.presets[i].pinned = preset.pinned != true
                                }
                            }
                            Menu("移动到") {
                                destinations { target in
                                    if let i = library.presets.firstIndex(where: { $0.id == preset.id }) {
                                        library.presets[i].folder = target
                                    }
                                }
                            }
                            Button("删除预设", role: .destructive) { removing = preset }.disabled(
                                library.presets.count <= 1)
                        } label: {
                            Image(systemName: "ellipsis.circle").padding(6)
                        }
                    }
                }
                .onMove { indices, target in
                    let list = visible
                    guard let first = indices.first, list.indices.contains(first) else { return }
                    var ordered = list
                    ordered.move(fromOffsets: indices, toOffset: target)
                    let ids = Set(list.map(\.id))
                    let slots = library.presets.indices.filter { ids.contains(library.presets[$0].id) }
                    for (slot, value) in zip(slots, ordered) { library.presets[slot] = value }
                }.moveDisabled(!search.isEmpty)
                Menu("从模板新建") {
                    ForEach(WatermarkEditor.shared.templates, id: \.id) { template in
                        Button(WatermarkEditor.shared.label(index: template.nameRes)) {
                            let p = PersonalPreset(
                                title: WatermarkEditor.shared.label(index: template.nameRes),
                                templateID: template.id, folder: directory)
                            library.presets.append(p)
                            library.selected = p.id
                            dismiss()
                        }
                    }
                }
            }
        }
        .scrollContentBackground(.hidden).background(JournalStyle.paper)
        .navigationTitle(directory == nil ? "内容预设" : library.path(directory))
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $editing) { p in
            PresetSheet(draft: library.selecting(p)) { library = $0 }
        }
        .searchable(text: $search, prompt: "搜索预设或路径")
        .environment(\.editMode, $editMode)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(editMode.isEditing ? "完成" : "排序") {
                    withAnimation { editMode = editMode.isEditing ? .inactive : .active }
                }.disabled(!search.isEmpty && !editMode.isEditing)
            }
        }
        .alert(
            "重命名", isPresented: Binding(get: { renameID != nil }, set: { if !$0 { renameID = nil } }),
            presenting: renameID
        ) { id in
            TextField("预设名称", text: $name)
            Button("取消", role: .cancel) {}
            Button("确定") {
                let value = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
                if !value.isEmpty, let i = library.presets.firstIndex(where: { $0.id == id }) {
                    library.presets[i].title = value
                }
            }
        }
        .alert("文件夹名称", isPresented: $naming) {
            TextField("名称", text: $name)
            Button("取消", role: .cancel) {}
            Button("确定") {
                let cleaned = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
                guard !cleaned.isEmpty else { return }
                let label = library.uniqueName(cleaned, parent: directory, skipping: renaming?.id)
                if let i = library.directories.firstIndex(where: { $0.id == renaming?.id }) {
                    library.folders?[i].name = label
                } else {
                    library.folders = library.directories + [PresetDirectory(name: label, parent: directory)]
                }
            }
        }
        .confirmationDialog(
            "删除后内容将移至上一级", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible
        ) {
            if let folder = deleting { Button("删除文件夹", role: .destructive) { library.removeFolder(folder) } }
        }
        .confirmationDialog(
            "删除选中预设？", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } }),
            titleVisibility: .visible
        ) {
            if let preset = removing {
                Button("删除预设", role: .destructive) {
                    guard library.presets.count > 1 else { return }
                    library.presets.removeAll { $0.id == preset.id }
                    if library.selected == preset.id { library.selected = library.presets[0].id }
                }
            }
        }
    }
}

extension PersonalLibrary {
    func selecting(_ id: UUID) -> Self {
        var copy = self
        copy.selected = id
        return copy
    }
}
