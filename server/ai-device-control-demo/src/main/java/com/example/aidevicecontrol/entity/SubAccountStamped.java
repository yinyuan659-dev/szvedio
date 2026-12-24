package com.example.aidevicecontrol.entity;

import com.example.aidevicecontrol.security.SubAccountContext;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;

/**
 * 日志类表的公共两列：这条是哪个子帐户操作的。写库时自动从 SubAccountContext 取，各处写日志的代码不用改。
 * 不是子帐户操作的（二级代理本人 / 总后台 / 用户自己 / 系统）两列都是 NULL。
 */
@MappedSuperclass
public abstract class SubAccountStamped {

    @Column(name = "sub_account_id")
    private Long subAccountId;

    /** 子帐户(xx)-二级代理(yy)，存当时的名字，子帐户删了也查得到 */
    @Column(name = "sub_operator", length = 200)
    private String subOperator;

    @PrePersist
    protected void stampSubAccount() {
        SubAccountContext.Current c = SubAccountContext.get();
        if (c == null) return;
        subAccountId = c.subId();
        subOperator = SubAccountContext.operatorText();
    }

    public Long getSubAccountId() { return subAccountId; }

    public String getSubOperator() { return subOperator; }
}
