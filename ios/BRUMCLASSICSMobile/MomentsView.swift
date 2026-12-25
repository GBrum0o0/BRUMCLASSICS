import SwiftUI

struct MomentsView: View {
    enum Filter: String, CaseIterable, Identifiable {
        case all = "Todos"
        case favorites = "Favoritos"
        var id: String { rawValue }
    }

    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var selected: BrumMoment?
    @State private var filter: Filter = .all
    private let columns = [GridItem(.adaptive(minimum: 155), spacing: 12)]

    private var visibleMoments: [BrumMoment] {
        switch filter {
        case .all: return store.moments
        case .favorites: return store.moments.filter(\.favorite)
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if !store.moments.isEmpty {
                    HStack(spacing: 8) {
                        ForEach(Filter.allCases) { item in
                            FilterChip(title: item.rawValue, selected: filter == item) {
                                filter = item
                            }
                        }
                        Spacer()
                        Text("\(visibleMoments.count)")
                            .font(.caption.bold().monospacedDigit())
                            .foregroundStyle(BrumTheme.muted)
                            .contentTransition(.numericText())
                            .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: visibleMoments.count)
                    }
                    .padding(.horizontal, 16)
                }

                if visibleMoments.isEmpty {
                    BrumCard {
                        VStack(spacing: 12) {
                            Image(systemName: filter == .favorites ? "star.slash" : "photo.on.rectangle.angled")
                                .font(.largeTitle)
                                .foregroundStyle(BrumTheme.muted)
                            Text(filter == .favorites ? "Nenhum momento favoritado" : "Sua galeria está vazia")
                                .font(.headline)
                                .foregroundStyle(BrumTheme.text)
                            Text(filter == .favorites
                                 ? "Toque em qualquer captura para favoritar e destacar suas melhores lembranças."
                                 : "Durante uma sessão no computador, use o BRUMCOMPANION para capturar um momento.")
                                .font(.subheadline)
                                .foregroundStyle(BrumTheme.muted)
                                .multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 24)
                    }
                    .padding(.horizontal, 16)
                } else {
                    LazyVGrid(columns: columns, spacing: 14) {
                        ForEach(visibleMoments) { moment in
                            Button {
                                AppHaptics.select()
                                selected = moment
                            } label: {
                                MomentTile(moment: moment)
                            }
                            .buttonStyle(BrumCardButtonStyle())
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
            .animation(reduceMotion ? .easeOut(duration: 0.12) : .spring(response: 0.28, dampingFraction: 0.86), value: filter)
            .padding(.top, 14)
            .padding(.bottom, 32)
        }
        .navigationTitle("BRUMMOMENTS")
        .background(BrumTheme.background.ignoresSafeArea())
        .sheet(item: $selected) { MomentEditor(moment: $0) }
    }
}

struct MomentTile: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let moment: BrumMoment
    @State private var image: UIImage?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ZStack(alignment: .topTrailing) {
                ZStack {
                    BrumTheme.elevated
                    if let image {
                        Image(uiImage: image).resizable().scaledToFill().transition(.opacity)
                    } else {
                        Image(systemName: "photo").foregroundStyle(BrumTheme.muted)
                    }
                }
                .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: image != nil)
                .aspectRatio(16.0 / 9.0, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .clipped()

                if moment.favorite {
                    Image(systemName: "star.fill")
                        .font(.caption2.bold())
                        .foregroundStyle(.black)
                        .padding(6)
                        .background(BrumTheme.primary, in: Circle())
                        .padding(6)
                }
            }
            Text(moment.gameTitle)
                .font(.subheadline.bold())
                .foregroundStyle(BrumTheme.text)
                .lineLimit(1)
            HStack(spacing: 4) {
                if !moment.location.isEmpty {
                    Image(systemName: "mappin.and.ellipse")
                        .font(.caption2)
                        .foregroundStyle(BrumTheme.primary)
                }
                Text(moment.location.isEmpty ? moment.category : moment.location)
                    .font(.caption2.bold())
                    .foregroundStyle(BrumTheme.primary)
                    .lineLimit(1)
            }
        }
        .padding(8)
        .background(BrumTheme.surface, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(BrumTheme.line, lineWidth: 1))
        .task(id: moment.imageFile) { image = await store.momentImage(moment) }
    }
}

struct MomentEditor: View {
    @EnvironmentObject private var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var value: BrumMoment
    @State private var image: UIImage?
    private let categories = ["MOMENTO", "SEGREDO", "CHEFE", "MAPA", "VISUAL"]

    init(moment: BrumMoment) { _value = State(initialValue: moment) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    ZStack {
                        BrumTheme.elevated
                        if let image {
                            Image(uiImage: image).resizable().scaledToFit()
                        } else {
                            ProgressView().tint(BrumTheme.primary)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .aspectRatio(16.0 / 9.0, contentMode: .fit)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(BrumTheme.line, lineWidth: 1))

                    VStack(alignment: .leading, spacing: 4) {
                        Text(value.category.isEmpty ? "MOMENTO" : value.category.uppercased())
                            .font(.caption2.bold())
                            .tracking(1.1)
                            .foregroundStyle(BrumTheme.primary)
                        Text(value.gameTitle)
                            .font(.title3.weight(.black))
                            .foregroundStyle(BrumTheme.text)
                    }

                    BrumCard {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("LOCALIZAÇÃO PARA LEMBRAR")
                                .font(.caption2.bold())
                                .foregroundStyle(BrumTheme.primary)
                            TextField("Ex.: Entrada da torre norte", text: $value.location)
                                .textFieldStyle(.plain)
                                .padding(12)
                                .background(BrumTheme.elevated, in: RoundedRectangle(cornerRadius: 10))
                                .foregroundStyle(BrumTheme.text)
                        }
                    }

                    BrumCard {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("ANOTAÇÃO")
                                .font(.caption2.bold())
                                .foregroundStyle(BrumTheme.primary)
                            TextEditor(text: $value.note)
                                .frame(minHeight: 100)
                                .padding(6)
                                .scrollContentBackground(.hidden)
                                .background(BrumTheme.elevated, in: RoundedRectangle(cornerRadius: 10))
                                .foregroundStyle(BrumTheme.text)
                        }
                    }

                    BrumCard {
                        VStack(alignment: .leading, spacing: 12) {
                            Text("CATEGORIA")
                                .font(.caption2.bold())
                                .foregroundStyle(BrumTheme.primary)
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(categories, id: \.self) { item in
                                        FilterChip(title: item, selected: value.category.uppercased() == item) {
                                            value.category = item
                                        }
                                    }
                                }
                            }
                            TextField("MOMENTO", text: $value.category)
                                .textFieldStyle(.plain)
                                .padding(12)
                                .background(BrumTheme.elevated, in: RoundedRectangle(cornerRadius: 10))
                                .foregroundStyle(BrumTheme.text)
                            Toggle("Favorito", isOn: $value.favorite)
                                .tint(BrumTheme.primary)
                                .foregroundStyle(BrumTheme.text)
                        }
                    }

                    Button("REMOVER CAPTURA", role: .destructive) {
                        Task { await store.removeMoment(value); dismiss() }
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
                .padding(20)
            }
            .background(BrumTheme.background.ignoresSafeArea())
            .navigationTitle("BRUMMOMENT")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Salvar") {
                        AppHaptics.success()
                        Task { await store.updateMoment(value); dismiss() }
                    }
                }
            }
            .onChange(of: value.favorite) { _ in AppHaptics.select() }
            .task { image = await store.momentImage(value) }
        }
    }
}
