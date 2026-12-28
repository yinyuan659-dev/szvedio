import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var auth: AuthStore

    private struct Quota: Identifiable {
        let id: String
        let title: String
    }

    private struct QuotaGroup: Identifiable {
        let id: String
        let items: [Quota]
    }

    private var groups: [QuotaGroup] {
        return [
            QuotaGroup(id: "激活配额", items: [
                Quota(id: "quotaSd", title: Level.name(1)),
                Quota(id: "quotaHd", title: Level.name(2)),
                Quota(id: "quotaFhd", title: Level.name(3)),
                Quota(id: "quota4k", title: Level.name(4)),
                Quota(id: "quotaLv5", title: Level.name(5)),
                Quota(id: "quotaDailyTrial", title: "日试用")
            ]),
            QuotaGroup(id: "升级配额", items: [
                Quota(id: "quotaUpgradeHd", title: "升" + Level.name(2)),
                Quota(id: "quotaUpgradeFhd", title: "升" + Level.name(3)),
                Quota(id: "quotaUpgrade4k", title: "升" + Level.name(4)),
                Quota(id: "quotaUpgradeLv5", title: "升" + Level.name(5))
            ]),
            QuotaGroup(id: "OTG 配额", items: [
                Quota(id: "quotaOtg1", title: "OTG-1"),
                Quota(id: "quotaOtg2", title: "OTG-2"),
                Quota(id: "quotaOtg3", title: "OTG-3"),
                Quota(id: "quotaOtg4", title: "OTG-4"),
                Quota(id: "quotaOtgUpgrade2", title: "升 OTG-2"),
                Quota(id: "quotaOtgUpgrade3", title: "升 OTG-3"),
                Quota(id: "quotaOtgUpgrade4", title: "升 OTG-4")
            ]),
            QuotaGroup(id: "其他配额", items: [
                Quota(id: "quotaTransfer", title: "移机"),
                Quota(id: "quotaPcSupreme", title: "PC至尊版"),
                Quota(id: "quotaPcOriginal", title: "PC原画质")
            ])
        ]
    }

    private let columns = [GridItem(.adaptive(minimum: 96), spacing: 10)]

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    Text(auth.displayName).font(.title3.bold())
                    Text(auth.isAgent ? "二级代理" : "子帐户 · 所属二级代理 \(auth.agentName)")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                }
                .padding(.vertical, 4)
                if !auth.isAgent { InfoRow("操作范围", auth.scopeText) }
            }

            actions

            ForEach(groups) { group in
                Section(group.id) {
                    LazyVGrid(columns: columns, spacing: 10) {
                        ForEach(group.items) { item in
                            quotaCell(title: item.title, value: "\(auth.quota(item.id))", empty: auth.quota(item.id) <= 0)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }

            Section {
                InfoRow("流量余额", Format.gb(auth.quota("points")))
            } footer: {
                Text(auth.isAgent ? "以上是你的余额，名下子帐户用的也是这些。" : "以上都是所属二级代理的余额，和其他子帐户共用。")
            }
        }
        .navigationTitle("记事本")
        .refreshable { await auth.refreshProfile() }
        .onAppear { Task { await auth.refreshProfile() } }
    }

    @ViewBuilder
    private var actions: some View {
        Section("功能") {
            if auth.can("canActivateMembers") {
                NavigationLink(destination: ActivateView(member: nil)) { Label("开通会员", systemImage: "person.badge.plus") }
            }
            if auth.can("canUpgradeMembers") && auth.canSearchMember {
                NavigationLink(destination: UpgradeView(member: nil)) { Label("升级会员", systemImage: "arrow.up.circle") }
            }
            if auth.can("canTransfer") {
                NavigationLink(destination: TransferView()) { Label("执行移机", systemImage: "arrow.left.arrow.right") }
            }
            if auth.canPcPage {
                NavigationLink(destination: PcView()) { Label("PC 端账号", systemImage: "desktopcomputer") }
            }
            if auth.can("canUseSrtPoints") {
                NavigationLink(destination: TrafficView()) { Label("流量", systemImage: "antenna.radiowaves.left.and.right") }
            }
            if auth.canDevicePage {
                NavigationLink(destination: DeviceView()) { Label("用户节点 / 设备重置", systemImage: "iphone.gen1") }
            }
            if auth.canManageAgents {
                NavigationLink(destination: AgentManageView()) { Label("代理管理", systemImage: "person.3") }
            }
            if auth.can("permMessages") {
                NavigationLink(destination: MessagesView()) { Label("留言管理", systemImage: "bubble.left.and.bubble.right") }
            }
        }
    }

    private func quotaCell(title: String, value: String, empty: Bool) -> some View {
        return VStack(spacing: 4) {
            Text(value).font(.title3.bold().monospacedDigit()).foregroundColor(empty ? .secondary : .primary)
            Text(title).font(.caption).foregroundColor(.secondary).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
        .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 10))
    }
}
