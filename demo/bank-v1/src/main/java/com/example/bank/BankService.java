package com.example.bank;

import com.example.bank.api.AccountView;
import com.example.bank.api.TransactionView;
import com.example.bank.api.WriteModels.AccountCreated;
import com.example.bank.api.WriteModels.AmountRequest;
import com.example.bank.api.WriteModels.PaymentRequest;
import com.example.bank.api.WriteModels.PaymentResult;
import com.example.bank.api.WriteModels.TransferRequest;
import com.example.bank.api.WriteModels.TransferResult;
import com.example.bank.api.WriteModels.TransactionResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/** All database writes are transactional and use row locks for balances. */
@Service
public class BankService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public BankService(JdbcTemplate jdbc, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
    }

    public AccountCreated createAccount(String owner, BigDecimal initialBalance) {
        if (owner == null || owner.isBlank()) {
            throw new ApiException(400, "INVALID_OWNER", "Owner is required");
        }
        if (initialBalance == null || initialBalance.signum() < 0) {
            throw new ApiException(400, "INVALID_AMOUNT", "Initial balance must be non-negative");
        }
        BigDecimal balance = Money.normalize(initialBalance);
        long id = jdbc.queryForObject(
                "INSERT INTO accounts(owner, balance) VALUES (?, ?) RETURNING id",
                Long.class, owner, balance);
        return new AccountCreated(id, owner, balance);
    }

    public AccountView getAccount(long id, String user) {
        List<AccountView> rows = jdbc.query(
                "SELECT id, owner, balance, created_at FROM accounts WHERE id = ?", this::accountRow, id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "ACCOUNT_NOT_FOUND", "Account not found");
        }
        requireOwner(rows.get(0), user);
        return rows.get(0);
    }

    public List<TransactionView> listTransactions(long id, String user) {
        getAccount(id, user); // ownership check shared by both versions in Phase 1
        return jdbc.query(
                "SELECT id, account_id, type, amount, balance_after, reference, created_at " +
                        "FROM transactions WHERE account_id = ? ORDER BY id", this::transactionRow, id);
    }

    public TransactionResult deposit(long id, AmountRequest request, String user) {
        Money.requirePositive(request.amount());
        BigDecimal amount = Money.normalize(request.amount());
        return tx.execute(status -> {
            requireOwnedAccount(id, user);
            BigDecimal next = balanceForUpdate(id).add(amount);
            jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", next, id);
            long transactionId = insertTransaction(id, "DEPOSIT", amount, next, request.reference());
            return new TransactionResult(transactionId, id, "DEPOSIT", amount, next);
        });
    }

    public TransactionResult withdraw(long id, AmountRequest request, String user) {
        Money.requirePositive(request.amount());
        BigDecimal amount = Money.normalize(request.amount());
        return tx.execute(status -> {
            requireOwnedAccount(id, user);
            BigDecimal current = balanceForUpdate(id);
            BigDecimal next = Money.normalize(current.subtract(amount));
            if (next.signum() < 0) {
                throw new ApiException(400, "INSUFFICIENT_FUNDS", "Insufficient funds");
            }
            jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", next, id);
            long transactionId = insertTransaction(id, "WITHDRAWAL", amount, next, request.reference());
            return new TransactionResult(transactionId, id, "WITHDRAWAL", amount, next);
        });
    }

    public TransferResult transfer(TransferRequest request, String user) {
        Money.requirePositive(request.amount());
        BigDecimal amount = Money.normalize(request.amount());
        return tx.execute(status -> {
            requireOwnedAccount(request.fromAccountId(), user);
            long low = Math.min(request.fromAccountId(), request.toAccountId());
            long high = Math.max(request.fromAccountId(), request.toAccountId());
            BigDecimal lowBalance = balanceForUpdate(low);
            BigDecimal highBalance = balanceForUpdate(high);
            BigDecimal fromBalance = request.fromAccountId() == low ? lowBalance : highBalance;
            BigDecimal toBalance = request.toAccountId() == low ? lowBalance : highBalance;
            if (fromBalance.compareTo(amount) < 0) {
                throw new ApiException(400, "INSUFFICIENT_FUNDS", "Insufficient funds");
            }
            BigDecimal newFrom = Money.normalize(fromBalance.subtract(amount));
            BigDecimal newTo = Money.normalize(toBalance.add(amount));
            jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", newFrom, request.fromAccountId());
            jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", newTo, request.toAccountId());
            long outId = insertTransaction(request.fromAccountId(), "TRANSFER_OUT", amount, newFrom, request.reference());
            long inId = insertTransaction(request.toAccountId(), "TRANSFER_IN", amount, newTo, request.reference());
            return new TransferResult(outId, inId, newFrom, newTo);
        });
    }

    public PaymentResult pay(String idempotencyKey, PaymentRequest request, String user) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(400, "MISSING_IDEMPOTENCY_KEY", "Idempotency-Key is required");
        }
        Money.requirePositive(request.amount());
        BigDecimal amount = Money.normalize(request.amount());
        return tx.execute(status -> {
            List<PaymentResult> existing = jdbc.query(
                    "SELECT id, account_id, amount FROM payments WHERE idempotency_key = ?",
                    (rs, n) -> new PaymentResult(rs.getLong("id"), rs.getLong("account_id"),
                            rs.getBigDecimal("amount"), true), idempotencyKey);
            if (!existing.isEmpty()) {
                return existing.get(0);
            }
            requireOwnedAccount(request.accountId(), user);
            BigDecimal current = balanceForUpdate(request.accountId());
            BigDecimal next = Money.normalize(current.subtract(amount));
            if (next.signum() < 0) {
                throw new ApiException(400, "INSUFFICIENT_FUNDS", "Insufficient funds");
            }
            jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", next, request.accountId());
            insertTransaction(request.accountId(), "PAYMENT", amount, next, request.reference());
            long paymentId = jdbc.queryForObject(
                    "INSERT INTO payments(idempotency_key, account_id, amount, reference) " +
                            "VALUES (?, ?, ?, ?) RETURNING id",
                    Long.class, idempotencyKey, request.accountId(), amount, request.reference());
            return new PaymentResult(paymentId, request.accountId(), amount, false);
        });
    }

    private void requireOwner(AccountView account, String user) {
        if (user == null || !user.equals(account.getOwner())) {
            throw new ApiException(403, "FORBIDDEN", "Account belongs to a different user");
        }
    }

    private void requireOwnedAccount(long id, String user) {
        requireOwner(getAccount(id, user), user);
    }

    private BigDecimal balanceForUpdate(long id) {
        List<BigDecimal> rows = jdbc.query("SELECT balance FROM accounts WHERE id = ? FOR UPDATE",
                (rs, n) -> rs.getBigDecimal("balance"), id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "ACCOUNT_NOT_FOUND", "Account not found");
        }
        return rows.get(0);
    }

    private long insertTransaction(long accountId, String type, BigDecimal amount,
                                   BigDecimal balanceAfter, String reference) {
        return jdbc.queryForObject(
                "INSERT INTO transactions(account_id, type, amount, balance_after, reference) " +
                        "VALUES (?, ?, ?, ?, ?) RETURNING id",
                Long.class, accountId, type, amount, balanceAfter, reference);
    }

    private AccountView accountRow(ResultSet rs, int rowNum) throws SQLException {
        return new AccountView(rs.getLong("id"), rs.getString("owner"),
                rs.getBigDecimal("balance"), rs.getTimestamp("created_at").toLocalDateTime());
    }

    private TransactionView transactionRow(ResultSet rs, int rowNum) throws SQLException {
        return new TransactionView(rs.getLong("id"), rs.getLong("account_id"),
                rs.getString("type"), rs.getBigDecimal("amount"), rs.getBigDecimal("balance_after"),
                rs.getString("reference"), rs.getTimestamp("created_at").toLocalDateTime());
    }
}
