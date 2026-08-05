package com.apistation.wallet.internal.application;

public record CreateWalletRechargeResult(
        WalletRechargeItem recharge,
        boolean created) {
}
