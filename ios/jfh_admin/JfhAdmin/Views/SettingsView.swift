import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()

    var body: some View {
        List {
            Section {
                InfoRow("账号", auth.profile?["subUsername"].string)
                InfoRow("昵称", auth.profile?["subNickname"].string)
                InfoRow("身份", "子帐户-二级代理")
                InfoRow("所属二级代理", auth.agentName)
            } footer: {
                Text("你的操作在日志里记为：\(auth.identityText)")
            }
            Section {
                NavigationLink("修改密码", destination: ChangePasswordView())
            }
            Section {
                InfoRow("版本", Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
                Button("退出登录", role: .destructive) {
                    runner.ask("退出登录？", message: "退出后需要重新输入密码。", button: "退出", destructive: true) {
                        auth.logout(kicked: false)
                    }
                }
            }
        }
        .navigationTitle("我的")
        .feedback(runner)
    }
}

struct ChangePasswordView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var oldPassword = ""
    @State private var newPassword = ""
    @State private var repeated = ""

    var body: some View {
        Form {
            Section {
                SecureField("原密码", text: $oldPassword)
                SecureField("新密码", text: $newPassword)
                SecureField("再输一次新密码", text: $repeated)
            } footer: {
                Text("6-20 位，不能太简单。改完后其他手机上的登录会失效。")
            }
            Section {
                SubmitButton(title: "保存", disabled: oldPassword.isEmpty || newPassword.isEmpty || repeated.isEmpty) {
                    submit()
                }
            }
        }
        .navigationTitle("修改密码")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func submit() {
        guard newPassword == repeated else {
            runner.warn("两次输入的新密码不一样")
            return
        }
        // 后端会去掉首尾空格再存，这里先去掉，免得记住的密码和实际的对不上
        let password = newPassword.trimmed
        runner.run {
            try await auth.changePassword(old: oldPassword, new: password)
            return "密码已修改"
        } after: {
            dismiss()
        }
    }
}
