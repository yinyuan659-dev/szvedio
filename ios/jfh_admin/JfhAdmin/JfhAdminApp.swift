import SwiftUI

/// 金凤凰管理端（桌面名称和图标是「记事本」）：给二级代理名下的「子帐户」用。
/// 账号由总后台或二级代理在网页后台开通，能做什么完全由分配的权限决定（后端也会再校验一次）。
@main
struct JfhAdminApp: App {
    @StateObject private var auth = AuthStore.shared
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(auth)
                .onChange(of: scenePhase) { phase in
                    // 回到前台刷新一次：权限和配额可能已经被上级改了
                    if phase == .active && auth.isLoggedIn {
                        Task { await auth.refreshProfile() }
                    }
                }
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var auth: AuthStore

    var body: some View {
        // 打开 App 先是记事本，写对那句话才看得到登录页；登录没过期的直接进管理界面
        if !auth.unlocked {
            NotesView()
        } else if !auth.isLoggedIn {
            LoginView()
        } else if auth.profile == nil {
            ProfileLoadingView()
        } else {
            MainTabView()
        }
    }
}

/// 有登录凭证但还没拿到权限（刚启动 / 没网）
struct ProfileLoadingView: View {
    @EnvironmentObject private var auth: AuthStore

    var body: some View {
        VStack(spacing: 16) {
            if let message = auth.profileError {
                Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundColor(.secondary)
                Text(message).foregroundColor(.secondary).multilineTextAlignment(.center)
                Button("重试") { Task { await auth.refreshProfile() } }.buttonStyle(.borderedProminent)
                Button("退出登录") { auth.logout(kicked: false) }
            } else {
                ProgressView()
                Text("正在加载…").foregroundColor(.secondary)
            }
        }
        .padding()
        .task { await auth.refreshProfile() }
    }
}
