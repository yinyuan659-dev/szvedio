import SwiftUI

struct LoginView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var username = ""
    @State private var password = ""
    @State private var remember = true

    var body: some View {
        NavigationView {
            Form {
                Section {
                    VStack(spacing: 10) {
                        Image("Logo")
                            .resizable()
                            .frame(width: 72, height: 72)
                            .clipShape(RoundedRectangle(cornerRadius: 16))
                        Text("记事本").font(.title2.bold())
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .listRowBackground(Color.clear)
                }

                Section {
                    TextField("账号", text: $username)
                        .textContentType(.username)
                        .plainInput()
                    SecureField("密码", text: $password)
                        .textContentType(.password)
                        .onSubmit(submit)
                    Toggle("记住密码", isOn: $remember)
                }

                Section {
                    SubmitButton(title: "登录", disabled: username.trimmed.isEmpty || password.isEmpty, action: submit)
                }
            }
            .navigationBarHidden(true)
        }
        .navigationViewStyle(.stack)
        .onAppear {
            if username.isEmpty { username = auth.savedUsername }
            if auth.kickedOut {
                auth.kickedOut = false
                runner.warn("请联系客服")
            }
        }
        .feedback(runner)
    }

    private func submit() {
        guard !username.trimmed.isEmpty, !password.isEmpty else { return }
        runner.run {
            do {
                try await auth.login(username: username.trimmed, password: password, remember: remember)
            } catch let error as APIError where error.message.contains("禁用") {
                throw APIError(status: error.status, message: "请联系客服")
            }
            return nil
        }
    }
}
