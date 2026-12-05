package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.MessageReply;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/**
 * 留言回复 Repository（§56.11 无限回复）
 */
@Repository
public interface MessageReplyRepository extends JpaRepository<MessageReply, Long> {

    /** 某条留言的全部回复（时间正序，对话流展示） */
    List<MessageReply> findByMessageIdOrderByCreatedAtAsc(Long messageId);

    /** 批量拉多条留言的回复（列表页一次查完，避免 N+1） */
    List<MessageReply> findByMessageIdInOrderByCreatedAtAsc(Collection<Long> messageIds);

    /** 某用户的全部未读回复（登录弹框用），时间正序 */
    List<MessageReply> findByUserIdAndReadByUserFalseOrderByCreatedAtAsc(Long userId);

    /** 某用户未读回复数 */
    long countByUserIdAndReadByUserFalse(Long userId);
}
