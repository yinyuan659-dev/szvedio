import SwiftUI

/// 页面上的提交操作：防重复点击、转圈、结果提示、二次确认
@MainActor
final class ActionRunner: ObservableObject {
    struct Notice: Identifiable {
        let id = UUID()
        let title: String
        let message: String
        let after: (@MainActor () -> Void)?
    }

    struct Confirm {
        let title: String
        let message: String
        let button: String
        let destructive: Bool
        let action: @MainActor () -> Void
    }

    @Published private(set) var busy = false
    @Published var notice: Notice?
    @Published var confirm: Confirm?

    /// work 返回要显示的成功提示，nil = 不提示；after 在用户点掉提示后执行
    func run(_ work: @escaping @MainActor () async throws -> String?, after: (@MainActor () -> Void)? = nil) {
        guard !busy else { return }
        busy = true
        Task {
            do {
                let message = try await work()
                busy = false
                if let message = message {
                    notice = Notice(title: "完成", message: message, after: after)
                } else {
                    after?()
                }
            } catch is CancellationError {
                busy = false
            } catch {
                busy = false
                notice = Notice(title: "没有成功", message: error.localizedDescription, after: nil)
            }
        }
    }

    func ask(_ title: String, message: String, button: String, destructive: Bool = false, action: @escaping @MainActor () -> Void) {
        confirm = Confirm(title: title, message: message, button: button, destructive: destructive, action: action)
    }

    func warn(_ message: String) {
        notice = Notice(title: "提示", message: message, after: nil)
    }
}

private struct ActionFeedback: ViewModifier {
    @ObservedObject var runner: ActionRunner

    func body(content: Content) -> some View {
        content
            .disabled(runner.busy)
            .overlay {
                if runner.busy {
                    ProgressView()
                        .padding(24)
                        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
                }
            }
            .alert(item: $runner.notice) { notice in
                Alert(title: Text(notice.title),
                      message: Text(notice.message),
                      dismissButton: .default(Text("好"), action: { notice.after?() }))
            }
            .confirmationDialog(runner.confirm?.title ?? "",
                                isPresented: confirmPresented,
                                titleVisibility: .visible,
                                presenting: runner.confirm) { confirm in
                Button(confirm.button, role: confirm.destructive ? .destructive : nil) { confirm.action() }
                Button("取消", role: .cancel) {}
            } message: { confirm in
                Text(confirm.message)
            }
    }

    private var confirmPresented: Binding<Bool> {
        return Binding(get: { runner.confirm != nil },
                       set: { shown in if !shown { runner.confirm = nil } })
    }
}

extension View {
    func feedback(_ runner: ActionRunner) -> some View {
        return modifier(ActionFeedback(runner: runner))
    }
}
