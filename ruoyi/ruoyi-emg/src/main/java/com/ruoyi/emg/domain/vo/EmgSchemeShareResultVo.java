package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 共享操作结果（E706）：返回本次记录与方案当前全部共享清单。
 *
 * <p>一次返回清单的理由与动作绑定相同：共享弹窗需要立刻刷新「已共享清单」，
 * 再发一次查询会引入一次可见的延迟，也给了「刚共享完却看不到自己刚加的那条」的窗口。</p>
 *
 * @param share   本次共享记录
 * @param shares  方案当前全部共享记录
 * @param schemeStatus 共享后的方案状态
 * @author 项目实施组
 */
public record EmgSchemeShareResultVo(EmgSchemeShareVo share, List<EmgSchemeShareVo> shares,
                                     String schemeStatus) {
}
