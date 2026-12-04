package com.example.bank;

import com.example.bank.api.WriteModels.TransferRequest;
import com.example.bank.api.WriteModels.TransferResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/transfers")
public class TransferController {
    private final BankService service;

    public TransferController(BankService service) {
        this.service = service;
    }

    @PostMapping
    public TransferResult transfer(@RequestHeader("X-User-Id") String user,
                                   @RequestBody TransferRequest request) {
        return service.transfer(request, user);
    }
}
