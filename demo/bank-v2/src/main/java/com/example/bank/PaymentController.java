package com.example.bank;

import com.example.bank.api.WriteModels.PaymentRequest;
import com.example.bank.api.WriteModels.PaymentResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
public class PaymentController {
    private final BankService service;

    public PaymentController(BankService service) {
        this.service = service;
    }

    @PostMapping
    public PaymentResult pay(@RequestHeader("X-User-Id") String user,
                             @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                             @RequestBody PaymentRequest request) {
        return service.pay(idempotencyKey, request, user);
    }
}
