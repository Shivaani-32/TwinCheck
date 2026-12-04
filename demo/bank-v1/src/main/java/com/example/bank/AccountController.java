package com.example.bank;

import com.example.bank.api.AccountView;
import com.example.bank.api.TransactionView;
import com.example.bank.api.WriteModels.AmountRequest;
import com.example.bank.api.WriteModels.CreateAccountRequest;
import com.example.bank.api.WriteModels.AccountCreated;
import com.example.bank.api.WriteModels.TransactionResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/accounts")
public class AccountController {
    private final BankService service;

    public AccountController(BankService service) {
        this.service = service;
    }

    @PostMapping
    public AccountCreated create(@RequestBody CreateAccountRequest request) {
        return service.createAccount(request.owner(), request.initialBalance());
    }

    @GetMapping("/{id}")
    public AccountView get(@PathVariable long id, @RequestHeader("X-User-Id") String user) {
        return service.getAccount(id, user);
    }

    @GetMapping("/{id}/transactions")
    public List<TransactionView> transactions(@PathVariable long id,
                                              @RequestHeader("X-User-Id") String user) {
        return service.listTransactions(id, user);
    }

    @PostMapping("/{id}/deposit")
    public TransactionResult deposit(@PathVariable long id,
                                     @RequestHeader("X-User-Id") String user,
                                     @RequestBody AmountRequest request) {
        return service.deposit(id, request, user);
    }

    @PostMapping("/{id}/withdraw")
    public TransactionResult withdraw(@PathVariable long id,
                                     @RequestHeader("X-User-Id") String user,
                                     @RequestBody AmountRequest request) {
        return service.withdraw(id, request, user);
    }
}
