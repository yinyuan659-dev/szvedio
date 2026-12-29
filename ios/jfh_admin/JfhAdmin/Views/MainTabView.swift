import SwiftUI

struct MainTabView: View {
    @EnvironmentObject private var auth: AuthStore

    var body: some View {
        TabView {
            tab { HomeView() }
                .tabItem { Label("首页", systemImage: "square.grid.2x2") }
            if auth.can("canManageMembers") {
                tab { MembersView() }
                    .tabItem { Label("会员", systemImage: "person.2") }
            }
            if auth.can("canViewOperationLogs") {
                tab { LogStatsView() }
                    .tabItem { Label("日志", systemImage: "list.bullet.rectangle") }
            }
            tab { SettingsView() }
                .tabItem { Label("我的", systemImage: "person.crop.circle") }
        }
    }

    private func tab<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        return NavigationView { content() }.navigationViewStyle(.stack)
    }
}
