import SwiftUI

/// 按完整昵称或设备号找会员（开通 / 升级共用）
struct MemberFinder: View {
    @Binding var found: Member?
    @ObservedObject var runner: ActionRunner
    @State private var nickname = ""

    var body: some View {
        Section {
            HStack {
                TextField("完整昵称或设备号", text: $nickname)
                    .plainInput()
                    .submitLabel(.search)
                    .onSubmit(search)
                Button("查找", action: search).disabled(nickname.trimmed.isEmpty)
            }
        } footer: {
            Text("昵称要写完整，设备号写 6 位以上就行。别人名下的会员要有「全网」权限才查得到。")
        }
    }

    private func search() {
        let name = nickname.trimmed
        guard !name.isEmpty else { return }
        runner.run {
            let json = try await APIClient.shared.get("/agent/members/search", ["nickname": name])
            guard json["found"].bool else {
                found = nil
                throw APIError(status: 0, message: json["message"].string ?? "没有找到该会员")
            }
            found = Member(json)
            return nil
        }
    }
}

struct MemberSummary: View {
    let member: Member

    var body: some View {
        Section("会员") {
            InfoRow("昵称", member.nickname)
            PlatformRow(name: member.platform)
            InfoRow("当前等级", member.levelText)
            if member.activated { InfoRow("到期", Format.time(member.expireAt)) }
            if let trial = member.trialCardExpireAt { InfoRow("日试用到", Format.time(trial)) }
            if let free = member.trialFreeUntil { InfoRow("其中不扣流量到", Format.time(free)) }
            if let owner = member.ownerRemark { InfoRow("账号所属人备注", owner) }
            InfoRow("日试用次数", "\(member.dailyTrialCount)")
        }
    }
}

// MARK: - 开通

struct ActivateView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var member: Member?
    /// 1 = 普通激活（1 年），3 = 日试用（1 天）
    @State private var codeType = 1
    @State private var level = 1
    /// 叠加日试用：4 = 日试用（送流量照常扣），5 = 原画质日试用（不扣流量）
    @State private var trialLevel = 4
    /// 会员是谁的，必填，移机跟着会员走；remark 是账号现在谁在用
    @State private var ownerRemark = ""
    @State private var remark = ""
    private let fixed: Bool
    private let onDone: () -> Void

    init(member: Member?, onDone: @escaping () -> Void = {}) {
        _member = State(initialValue: member)
        _ownerRemark = State(initialValue: member?.ownerRemark ?? "")
        _remark = State(initialValue: member?.remark ?? "")
        _level = State(initialValue: Self.startLevel(member))
        fixed = member != nil
        self.onDone = onDone
    }

    var body: some View {
        Form {
            if !fixed {
                MemberFinder(found: $member, runner: runner)
            }
            if let member = member {
                MemberSummary(member: member)
                ownerSection
                options(member)
                if member.activated && member.canDailyTrial {
                    trialOptions(member)
                }
            }
        }
        .onChange(of: member?.id) { _ in
            codeType = 1
            level = Self.startLevel(member)
            ownerRemark = member?.ownerRemark ?? ""
        }
        .navigationTitle("开通会员")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    /// 开通、续费、日试用共用这一栏
    private var ownerSection: some View {
        Section {
            TextField("必填，会员是谁的", text: $ownerRemark)
        } header: {
            Text("账号所属人备注")
        } footer: {
            Text("记会员归谁，移机时跟着会员走。下面的「备注」记账号现在谁在用，不跟着走。")
        }
    }

    /// 还差哪个必填的没填
    private var missing: String? {
        if ownerRemark.trimmed.isEmpty { return "请先填写账号所属人备注。" }
        if ownerRemark.trimmed.count > 200 { return "账号所属人备注最多 200 字。" }
        if remark.trimmed.isEmpty { return "请先填写备注。" }
        return nil
    }

    /// 已开通的默认选原等级（= 续费），免得一点就把等级改低了
    private static func startLevel(_ member: Member?) -> Int {
        guard let m = member, m.activated, (1...m.maxLevel).contains(m.level) else { return 1 }
        return m.level
    }

    private func usesOtgQuota(_ member: Member) -> Bool { return member.isOtg && codeType == 1 }

    private func levels(_ member: Member) -> [Int] { return usesOtgQuota(member) ? [1, 2, 3, 4] : [1, 2, 3, 4, 5] }

    private func remaining(_ member: Member, _ level: Int) -> Int {
        if codeType == 3 { return auth.quota("quotaDailyTrial") }
        if usesOtgQuota(member) { return auth.quota("quotaOtg\(level)") }
        let keys = [1: "quotaSd", 2: "quotaHd", 3: "quotaFhd", 4: "quota4k", 5: "quotaLv5"]
        return auth.quota(keys[level] ?? "")
    }

    private func levelTitle(_ member: Member, _ level: Int) -> String {
        if codeType == 3 && level == 5 { return "原画质日试用（不扣流量）" }
        return (usesOtgQuota(member) ? "OTG-\(level) " : "") + Level.name(level)
    }

    @ViewBuilder
    private func options(_ member: Member) -> some View {
        Section {
            if !member.activated {
                Picker("类型", selection: $codeType) {
                    Text("正式 1 年").tag(1)
                    Text("日试用 1 天").tag(3)
                }
                .pickerStyle(.segmented)
                .onChange(of: codeType) { _ in
                    if !levels(member).contains(level) { level = 4 }
                }
            }
            Picker("等级", selection: $level) {
                ForEach(levels(member), id: \.self) { item in
                    Text(levelTitle(member, item)).tag(item)
                }
            }
            InfoRow("剩余配额", "\(remaining(member, level))")
            HStack {
                Text("备注")
                TextField("必填", text: $remark).multilineTextAlignment(.trailing)
            }
        } footer: {
            Text(usesOtgQuota(member) ? "该账号是 OTG 专版，扣 OTG 配额。" : (auth.isAgent ? "扣你的配额。" : "扣所属二级代理的配额。"))
        }
        Section {
            SubmitButton(title: member.activated ? (level == member.level ? "续费" : "开通（改等级）") : "开通",
                        disabled: remaining(member, level) <= 0 || missing != nil) { confirm(member) }
        } footer: {
            if let missing = missing { Text(missing) }
        }
    }

    /// 已开通的会员、正在日试用的账号：叠加 1 天全部档位，会员原等级和到期不动
    @ViewBuilder
    private func trialOptions(_ member: Member) -> some View {
        Section {
            if !member.isOtg {
                Picker("哪一种", selection: $trialLevel) {
                    Text("日试用").tag(4)
                    Text("原画质日试用").tag(5)
                }
                .pickerStyle(.segmented)
            }
            InfoRow("剩余配额", "\(auth.quota("quotaDailyTrial"))")
            HStack {
                Text("备注")
                TextField("必填", text: $remark).multilineTextAlignment(.trailing)
            }
        } header: {
            Text("日试用 1 天")
        } footer: {
            Text((member.isOtg || trialLevel == 4 ? "日试用：送流量，推流照常扣。" : "原画质日试用：不扣流量，也不送。")
                + "1 天内全部档位都能用，会员原来的等级和到期时间不变。已经在日试用的，时间往后加 1 天；两种可以混着叠，先用不扣流量的。")
        }
        Section {
            SubmitButton(title: "开日试用", disabled: auth.quota("quotaDailyTrial") <= 0 || missing != nil) { confirmTrial(member) }
        } footer: {
            if let missing = missing { Text(missing) }
        }
    }

    private func confirmTrial(_ member: Member) {
        runner.ask("给 \(member.nickname) 开\(!member.isOtg && trialLevel == 5 ? "原画质日试用" : "日试用")？",
                   message: "类型：\(member.platform)。全部档位可用 1 天，正在日试用的往后加 1 天。所属人：\(ownerRemark.trimmed)。备注：\(remark.trimmed)。会扣 1 个日试用配额，不能撤销。",
                   button: "确认开通") {
            submit(member, level: member.isOtg ? 4 : trialLevel, codeType: 3)
        }
    }

    private func confirm(_ member: Member) {
        let period = codeType == 3 ? "日试用 1 天" : "正式 1 年"
        let quotaName = codeType == 3 ? "日试用" : (usesOtgQuota(member) ? "OTG-\(level)" : Level.name(level))

        if member.activated && codeType == 1 && level == member.level {
            // 同等级续费
            runner.ask("给 \(member.nickname) 续费？",
                       message: "类型：\(member.platform)。\(Level.name(level))，续期 1 年（在原到期时间上累加）。所属人：\(ownerRemark.trimmed)。备注：\(remark.trimmed)。会扣 1 个\(quotaName)配额，不能撤销。",
                       button: "确认续费") {
                submit(member, level: level, codeType: codeType)
            }
        } else if member.activated && codeType == 1 && level != member.level {
            // 不同等级，覆盖
            runner.ask("给 \(member.nickname) 更换等级？",
                       message: "类型：\(member.platform)。\(Level.name(member.level)) → \(Level.name(level))，按新等级计算 1 年，覆盖原等级。所属人：\(ownerRemark.trimmed)。备注：\(remark.trimmed)。会扣 1 个\(quotaName)配额，不能撤销。",
                       button: "确认开通") {
                submit(member, level: level, codeType: codeType)
            }
        } else {
            // 新开通 或 日试用
            runner.ask("给 \(member.nickname) 开通？",
                       message: "类型：\(member.platform)。\(codeType == 3 ? levelTitle(member, level) : Level.name(level))，\(period)。所属人：\(ownerRemark.trimmed)。备注：\(remark.trimmed)。会扣 1 个\(quotaName)配额，不能撤销。",
                       button: "确认开通") {
                submit(member, level: level, codeType: codeType)
            }
        }
    }

    private func submit(_ member: Member, level: Int, codeType: Int) {
        let request: [String: Any] = ["userId": member.id, "level": level, "codeType": codeType,
                                      "ownerRemark": ownerRemark.trimmed, "remark": remark.trimmed]
        runner.run {
            let json = try await APIClient.shared.post("/agent/members/activate", request)
            await auth.refreshProfile()
            return json["message"].string ?? "开通成功"
        } after: {
            // 等用户看完提示再通知上一页刷新：上一页一刷新，进来的那个按钮可能就没了，会把这页直接弹回去
            onDone()
            dismiss()
        }
    }
}

// MARK: - 升级

struct UpgradeView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var member: Member?
    @State private var target = 0
    @State private var code = ""
    private let fixed: Bool
    private let onDone: () -> Void

    init(member: Member?, onDone: @escaping () -> Void = {}) {
        _member = State(initialValue: member)
        fixed = member != nil
        self.onDone = onDone
    }

    var body: some View {
        Form {
            if !fixed {
                MemberFinder(found: $member, runner: runner)
            }
            if let member = member {
                MemberSummary(member: member)
                if !member.activated {
                    Section { Text("该会员还没开通，请先用「开通会员」。").foregroundColor(.secondary) }
                } else if targets(member).isEmpty {
                    Section { Text("已经是最高等级。").foregroundColor(.secondary) }
                } else {
                    options(member)
                }
            }
        }
        .navigationTitle("升级会员")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func targets(_ member: Member) -> [Int] {
        return [2, 3, 4, 5].filter { $0 > member.level && $0 <= member.maxLevel }
    }

    private func remaining(_ member: Member, _ level: Int) -> Int {
        if member.isOtg { return auth.quota("quotaOtgUpgrade\(level)") }
        let keys = [2: "quotaUpgradeHd", 3: "quotaUpgradeFhd", 4: "quotaUpgrade4k", 5: "quotaUpgradeLv5"]
        return auth.quota(keys[level] ?? "")
    }

    @ViewBuilder
    private func options(_ member: Member) -> some View {
        Section {
            Picker("升到", selection: $target) {
                Text("请选择").tag(0)
                ForEach(targets(member), id: \.self) { level in
                    Text("\(Level.name(level))（剩 \(remaining(member, level))）").tag(level)
                }
            }
        } footer: {
            Text("可以越级，只扣 1 个目标等级的升级配额；名下有现成的升级码时先用现成的。到期时间不变。" + (member.isOtg ? "该账号是 OTG 专版，扣 OTG 升级配额。" : ""))
        }
        Section {
            SubmitButton(title: "升级", disabled: !targets(member).contains(target)) {
                runner.ask("把 \(member.nickname) 升级？",
                           message: "类型：\(member.platform)。\(Level.name(member.level)) → \(Level.name(target))，会用掉 1 个升级配额，不能撤销。",
                           button: "确认升级") {
                    submit(member)
                }
            }
        }
        Section {
            TextField("升级码", text: $code).plainInput()
            SubmitButton(title: "用升级码升级", disabled: code.trimmed.isEmpty) {
                runner.ask("用升级码升级 \(member.nickname)？",
                           message: "类型：\(member.platform)。升到升级码对应的等级，升级码用掉后不能再用，不能撤销。",
                           button: "确认升级") {
                    submitCode(member)
                }
            }
        } header: {
            Text("或者用升级码")
        } footer: {
            Text("升级码的等级要比当前等级高，可以越级，到期时间不变。" + (member.isOtg ? "该账号是 OTG 专版，只能用 OTG 升级码。" : ""))
        }
    }

    private func submitCode(_ member: Member) {
        let value = code.trimmed
        runner.run {
            let json = try await APIClient.shared.post("/agent/members/upgrade-with-code", ["userId": member.id, "upgradeCode": value])
            await auth.refreshProfile()
            return json["message"].string ?? "升级成功"
        } after: {
            onDone()
            dismiss()
        }
    }

    private func submit(_ member: Member) {
        let level = target
        runner.run {
            let json = try await APIClient.shared.post("/agent/members/upgrade", ["userId": member.id, "level": level])
            await auth.refreshProfile()
            return json["message"].string ?? "升级成功"
        } after: {
            // 等用户看完提示再通知上一页刷新：上一页一刷新，进来的那个按钮可能就没了，会把这页直接弹回去
            onDone()
            dismiss()
        }
    }
}

// MARK: - 改等级（降级 / 改试用不用码；升级或同级要激活码，和网页后台一样）

struct ChangeLevelView: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var level: Int
    @State private var code = ""
    private let member: Member
    private let onDone: () -> Void

    init(member: Member, onDone: @escaping () -> Void) {
        self.member = member
        self.onDone = onDone
        _level = State(initialValue: member.activated ? max(member.level - 1, 0) : 0)
    }

    private var needsCode: Bool { return level > 0 && !(member.activated && level < member.level) }

    var body: some View {
        Form {
            MemberSummary(member: member)
            Section {
                Picker("新等级", selection: $level) {
                    ForEach(0...member.maxLevel, id: \.self) { item in Text(Level.name(item)).tag(item) }
                }
                if needsCode {
                    TextField("\(Level.name(level))激活码", text: $code).plainInput()
                }
            } footer: {
                Text(needsCode ? "升级或同级变更需要对应等级的激活码。" : "降级和改为试用不需要激活码。")
            }
            Section {
                SubmitButton(title: "修改", disabled: needsCode && code.trimmed.isEmpty) {
                    runner.ask("修改 \(member.nickname) 的等级？",
                               message: "类型：\(member.platform)。\(member.levelText) → \(Level.name(level))" + (level == 0 ? "，会员资格会被取消。" : "。"),
                               button: "确认修改", destructive: true) { submit() }
                }
            }
        }
        .navigationTitle("改等级")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func submit() {
        var body: [String: Any] = ["level": level]
        if needsCode { body["activationCode"] = code.trimmed }
        let request = body
        runner.run {
            let json = try await APIClient.shared.post("/agent/members/\(member.id)/change-level", request)
            return json["message"].string ?? "修改成功"
        } after: {
            // 等用户看完提示再通知上一页刷新：上一页一刷新，进来的那个按钮可能就没了，会把这页直接弹回去
            onDone()
            dismiss()
        }
    }
}
