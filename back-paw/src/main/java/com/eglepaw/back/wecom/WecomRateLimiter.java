package com.eglepaw.back.wecom;

import com.eglepaw.back.entity.WecomAccount;
import com.eglepaw.back.mapper.WecomAccountMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 发送前账号闸门: 只校验账号绑定与状态(含 RATE_LIMIT_POPUP 自动 ban 的熔断),
 * 不做量化限流 —— 反风控依赖端侧 RPA 拟人化执行(每设备 FIFO 串行天然限速)。
 */
@Service
public class WecomRateLimiter {

    private final WecomAccountMapper accountMapper;

    public WecomRateLimiter(WecomAccountMapper accountMapper) {
        this.accountMapper = accountMapper;
    }

    /** @return null=通过, 否则拒单原因 */
    public String checkSend(WecomAccount account) {
        if (account == null) {
            return "ACCOUNT_NOT_FOUND";
        }
        if (!"normal".equals(account.getStatus())) {
            return "ACCOUNT_" + account.getStatus().toUpperCase();
        }
        return null;
    }

    /** 发送任务出队(开始执行)时调用, 记录最近发送时间(账号页展示用)。 */
    public void markSent(WecomAccount account) {
        account.setLastSendTime(LocalDateTime.now());
        accountMapper.updateById(account);
    }
}
