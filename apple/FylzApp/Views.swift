import FylzKit
import QuickLook
import SwiftUI
import UniformTypeIdentifiers

struct RootView: View {
    @EnvironmentObject private var model: Model
    @State private var password = ""

    var body: some View {
        NavigationStack(path: $model.path) {
            FolderView(folder: Model.documents.path)
                .navigationDestination(for: Place.self) { place in
                    switch place {
                    case .folder(let path): FolderView(folder: path)
                    case .archive(let session, let inner): ArchiveView(session: session, inner: inner)
                    }
                }
        }
        .background(Color.ground)
        .overlay(alignment: .bottom) { Status().padding(.bottom, 72) }
        .quickLookPreview($model.preview)
        .alert(model.lock?.wrong == true ? "That password is not right" : "\(model.lock?.name ?? "") has a password",
               isPresented: Binding(get: { model.lock != nil }, set: { if !$0 { model.lock = nil } }),
               presenting: model.lock) { lock in
            SecureField("Password", text: $password)
            Button("Cancel", role: .cancel) { password = "" }
            Button("Open") {
                let given = password
                password = ""
                lock.retry(given)
            }
        }
    }
}

/// A folder of Fylz's own: what was unpacked and packed here. The first screen is the top of it.
struct FolderView: View {
    let folder: String

    private enum Picking { case archive, files }

    @EnvironmentObject private var model: Model
    @State private var items: [Item]?
    @State private var picking = false
    @State private var purpose = Picking.archive
    @State private var packing: Packing?
    @State private var renaming: Item?
    @State private var newName = ""
    @State private var deleting: Item?
    @State private var showAbout = false

    private var isTop: Bool { folder == Model.documents.path }

    var body: some View {
        Group {
            if let items, items.isEmpty {
                VStack(spacing: 16) {
                    Image(systemName: isTop ? "archivebox" : "folder")
                        .font(.system(size: 54, weight: .ultraLight))
                        .foregroundStyle(Color.folderFill)
                        .accessibilityHidden(true)
                    Text(isTop ? "Open an archive to look inside" : "Nothing here yet")
                        .foregroundStyle(Color.quiet)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                List(items ?? []) { item in
                    Button { open(item) } label: { ItemRow(item: item) }
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                        .contextMenu { menu(for: item) }
                        .swipeActions {
                            Button(role: .destructive) { deleting = item } label: { Label("Delete", systemImage: "trash") }
                        }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
            }
        }
        .background(Color.ground)
        .navigationTitle(isTop ? "Fylz" : (folder as NSString).lastPathComponent)
        .toolbar {
            if isTop {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button { showAbout = true } label: { Label("About", systemImage: "info.circle") }
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            HStack(spacing: 10) {
                Button { pick(.files) } label: { Label("Pack files", systemImage: "archivebox") }
                    .buttonStyle(Capsules())
                Button { pick(.archive) } label: { Label("Open", systemImage: "folder") }
                    .buttonStyle(Capsules(primary: true))
            }
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity)
        }
        .fileImporter(isPresented: $picking,
                      allowedContentTypes: purpose == .archive ? [.item] : [.item, .folder],
                      allowsMultipleSelection: purpose == .files) { result in
            guard case .success(let urls) = result, let first = urls.first else { return }
            if purpose == .archive { model.open(first) } else { packing = Packing(urls: urls) }
        }
        .sheet(item: $packing) { PackSheet(packing: $0, folder: folder) }
        .sheet(isPresented: $showAbout) { AboutView() }
        .alert("Rename", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } }),
               presenting: renaming) { item in
            TextField("Name", text: $newName)
            Button("Cancel", role: .cancel) {}
            Button("Rename") { model.rename(item, to: newName) }
        }
        .confirmationDialog("Delete \(deleting?.name ?? "")?",
                            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
                            titleVisibility: .visible, presenting: deleting) { item in
            Button("Delete", role: .destructive) { model.delete([item]) }
        } message: { _ in
            Text("This can\u{2019}t be undone.")
        }
        .task(id: model.revision) { await read() }
        .refreshable { await read() }
    }

    @ViewBuilder private func menu(for item: Item) -> some View {
        ShareLink(item: URL(fileURLWithPath: item.path))
        Button { packing = Packing(urls: [URL(fileURLWithPath: item.path)]) } label: {
            Label("Pack\u{2026}", systemImage: "archivebox")
        }
        Button {
            newName = item.name
            renaming = item
        } label: { Label("Rename\u{2026}", systemImage: "pencil") }
        Button(role: .destructive) { deleting = item } label: { Label("Delete\u{2026}", systemImage: "trash") }
    }

    private func pick(_ what: Picking) {
        purpose = what
        picking = true
    }

    private func open(_ item: Item) {
        let url = URL(fileURLWithPath: item.path)
        if item.folder {
            model.path.append(.folder(item.path))
        } else if item.kind == "archive" {
            model.open(url)
        } else {
            model.preview = url
        }
    }

    private func read() async {
        let folder = self.folder
        items = await Task.detached { (try? Core.list(folder)) ?? [] }.value
    }
}

struct Packing: Identifiable {
    let id = UUID()
    var urls: [URL]
}

struct PackSheet: View {
    let packing: Packing
    let folder: String

    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var format = "zip"
    @State private var password = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text(packing.urls.count == 1 ? "Pack \(packing.urls[0].lastPathComponent)"
                                         : "Pack \(packing.urls.count) items")
                .font(.title2.weight(.semibold))
                .lineLimit(2)
            TextField("Name", text: $name).modifier(FieldLook()).autocorrectionDisabled()
            Picker("Format", selection: $format) {
                Text("ZIP").tag("zip")
                Text("TAR.GZ").tag("tar.gz")
                Text("TAR.XZ").tag("tar.xz")
            }
            .pickerStyle(.segmented)
            SecureField(format == "zip" ? "Password, if you want one" : "Only a ZIP can have a password", text: $password)
                .textContentType(.newPassword)
                .modifier(FieldLook())
                .disabled(format != "zip")
                .opacity(format == "zip" ? 1 : 0.4)
            HStack {
                Spacer()
                Button("Cancel") { dismiss() }.buttonStyle(Capsules())
                Button("Pack") {
                    model.pack(packing.urls, name: name.trimmingCharacters(in: .whitespaces), format: format,
                               password: format == "zip" ? password : "", into: URL(fileURLWithPath: folder))
                    dismiss()
                }
                .buttonStyle(Capsules(primary: true))
                .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
            }
            Spacer(minLength: 0)
        }
        .padding(28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.ground)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onAppear { name = Words.archiveName(for: packing.urls.map(\.lastPathComponent)) }
    }

    private struct FieldLook: ViewModifier {
        func body(content: Content) -> some View {
            content.padding(.horizontal, 18).frame(minHeight: 48).background(Color.field, in: Capsule())
        }
    }
}

/// The inside of an archive, one folder at a time.
struct ArchiveView: View {
    let session: ArchiveSession
    let inner: String

    @EnvironmentObject private var model: Model
    @State private var items: [Item] = []
    @State private var selected: Set<String> = []
    @State private var selecting = false
    @State private var choosingFolder = false

    var body: some View {
        List(items) { item in
            Button { press(item) } label: {
                HStack {
                    ItemRow(item: item)
                    if selecting {
                        Image(systemName: selected.contains(item.path) ? "checkmark.circle.fill" : "circle")
                            .font(.title3)
                            .foregroundStyle(selected.contains(item.path) ? Color.moss : Color.quiet)
                    }
                }
            }
            .accessibilityAddTraits(selected.contains(item.path) ? .isSelected : [])
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
            .contextMenu {
                Button { model.unpack(session, only: [item.path]) } label: {
                    Label("Unpack", systemImage: "square.and.arrow.down")
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(Color.ground)
        .navigationTitle(inner.isEmpty ? session.url.lastPathComponent : (inner as NSString).lastPathComponent)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button(selecting ? "Done" : "Select") {
                    selecting.toggle()
                    selected = []
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            HStack(spacing: 10) {
                Button { choosingFolder = true } label: { Label("Unpack to\u{2026}", systemImage: "folder") }
                    .buttonStyle(Capsules())
                Button { unpack(into: nil) } label: {
                    Label(selected.isEmpty ? "Unpack" : "Unpack \(selected.count)", systemImage: "square.and.arrow.down")
                }
                .buttonStyle(Capsules(primary: true))
            }
            .disabled(selecting && selected.isEmpty)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity)
        }
        .fileImporter(isPresented: $choosingFolder, allowedContentTypes: [.folder]) { result in
            if case .success(let url) = result { unpack(into: url) }
        }
        .task {
            let id = session.info.id
            let inner = self.inner
            items = await Task.detached { (try? Core.entries(of: id, in: inner)) ?? [] }.value
        }
    }

    private func press(_ item: Item) {
        if selecting {
            if selected.remove(item.path) == nil { selected.insert(item.path) }
        } else if item.folder {
            model.path.append(.archive(session, inner: item.path))
        } else {
            model.look(at: item, in: session)
        }
    }

    /// The selection, or all of the archive, or the folder one is in.
    private func unpack(into folder: URL?) {
        let only = selected.isEmpty ? (inner.isEmpty ? [] : [inner]) : selected.sorted()
        selecting = false
        selected = []
        model.unpack(session, only: only, into: folder)
    }
}

struct AboutView: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("Fylz").font(.title.weight(.semibold))
            Text("Opens, previews, unpacks and packs archives. What you unpack is in the Files app, under On My iPhone, Fylz.")
            Text("No account, no ads, no tracking, and no connection to the internet.")
            Text(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
                .foregroundStyle(Color.quiet)
            Spacer()
            Button("Done") { dismiss() }.buttonStyle(Capsules(primary: true)).frame(maxWidth: .infinity)
        }
        .padding(28)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.ground)
        .presentationDetents([.medium])
    }
}
