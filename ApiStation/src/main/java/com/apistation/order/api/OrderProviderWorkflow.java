package com.apistation.order.api;

/** 供应商编排使用的订单短事务入口；实现负责用户锁、订单锁、状态历史和资金恢复。 */
public interface OrderProviderWorkflow {

    ProviderOrderContext prepare(PrepareProviderOrderCommand command);

    ProviderOrderContext recordAllocation(RecordProviderAllocationCommand command);

    ProviderOrderContext fail(FailProviderOrderCommand command);
}
