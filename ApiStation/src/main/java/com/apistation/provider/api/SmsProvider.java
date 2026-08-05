package com.apistation.provider.api;

/**
 * 短信供应商的统一窄契约。
 *
 * <p>实现负责把具体上游字段、凭据和 SDK 类型转换为本包中的稳定类型。调用方负责订单状态、
 * 钱包和事务编排，本接口及其实现不得直接修改这些业务状态。</p>
 */
public interface SmsProvider {

    /** 返回稳定的本地供应商编码。 */
    String providerCode();

    /** 返回适配器明确支持的能力。 */
    SmsProviderCapabilities capabilities();

    /** 申请一个短信接收号码。 */
    SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request) throws SmsProviderException;

    /** 查询已申请号码在供应商侧的归一化状态。 */
    SmsAllocationSnapshot queryAllocation(SmsAllocationQuery query) throws SmsProviderException;

    /** 取消或释放已申请号码。 */
    SmsCancellationResult cancelAllocation(SmsCancellationRequest request) throws SmsProviderException;

    /** 拉取已申请号码收到的短信。 */
    SmsMessageBatch pullMessages(SmsMessageQuery query) throws SmsProviderException;
}
