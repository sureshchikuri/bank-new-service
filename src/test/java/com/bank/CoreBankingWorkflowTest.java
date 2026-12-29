package com.bank;

import java.util.UUID;
import java.math.BigDecimal;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=BankApplication.class, properties={"bank.monitoring.enabled=true","bank.audit.query.enabled=true","bank.fraud.review.enabled=true","management.health.mail.enabled=false","bank.card.issuance.enabled=true","bank.card.lifecycle.enabled=true","bank.card.debit-purchase.enabled=true","bank.card.credit.enabled=true","bank.card.query.enabled=true","bank.fixed-deposit.premature-closure.enabled=true","bank.loan.application.enabled=true","bank.loan.decision.enabled=true","bank.loan.disbursement.enabled=true","bank.loan.repayment.enabled=true","bank.loan.query.enabled=true","bank.transfer-recovery.retention.enabled=true","bank.transfer-recovery.retention.days=1"})
@AutoConfigureMockMvc
class CoreBankingWorkflowTest {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
        r.add("BANK_JWT_SECRET",()->java.util.Base64.getEncoder().encodeToString(new byte[32]));
        r.add("BANK_KYC_KEY",()->java.util.Base64.getEncoder().encodeToString(new byte[32]));
        r.add("BANK_MAIL_FROM",()->"bank@example.test");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.oauth2.jwt.JwtEncoder encoder;
    @Autowired com.bank.deposit.FixedDepositMaturityService maturity;
    @Autowired com.bank.card.CreditCardReconciliationService reconciliation;
    @MockitoBean JavaMailSender mail;
    private static final String PASSWORD="test-password-123";
    private String credentials(String email) throws Exception {
        return json.writeValueAsString(java.util.Map.of("email",email,"password",PASSWORD));
    }
    private String login(String email) throws Exception {
        return "Bearer "+json.readTree(mvc.perform(post("/api/auth/login").contentType("application/json").content(credentials(email)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("accessToken").asText();
    }
    private long id(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    @Test void registrationActivationKycAndBalancedLedger() throws Exception {
        String email=UUID.randomUUID()+"@example.test", adminEmail=UUID.randomUUID()+"@example.test";
        mvc.perform(post("/api/auth/register").contentType("application/json").content(credentials(email))).andExpect(status().isAccepted());
        mvc.perform(post("/api/auth/login").contentType("application/json").content(credentials(email))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/activation/request").contentType("application/json").content(json.writeValueAsString(java.util.Map.of("email",email)))).andExpect(status().isAccepted());
        var message=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        var matcher=java.util.regex.Pattern.compile("verification code is ([0-9]{8})").matcher(message.getValue().getText());
        assertTrue(matcher.find());
        mvc.perform(post("/api/auth/activation/verify").contentType("application/json").content(json.writeValueAsString(java.util.Map.of("email",email,"code",matcher.group(1))))).andExpect(status().isNoContent());
        String customer=login(email);
        jdbc.update("INSERT INTO bank_users(email,password_hash,role,enabled) VALUES (?,?,'ADMIN',true)",adminEmail,new BCryptPasswordEncoder(12).encode(PASSWORD));
        String admin=login(adminEmail);
        long profile=id(mvc.perform(post("/api/customers/me").header("Authorization",customer).contentType("application/json")
            .content("{\"fullName\":\"Test Customer\",\"dateOfBirth\":\"1990-01-01\",\"phone\":\"9999999999\",\"address\":\"Test\",\"pan\":\"AAAAA0000A\",\"aadhaar\":\"200000000000\"}")).andExpect(status().isCreated()));
        mvc.perform(post("/api/accounts").header("Authorization",customer).contentType("application/json").content("{\"type\":\"SAVINGS\"}")).andExpect(status().isForbidden());

        for(String queue : java.util.List.of("customers","accounts","cheques","loans")){
            String url="/api/admin/"+queue+"/pending";
            mvc.perform(get(url).header("Authorization",customer)).andExpect(status().isForbidden());
            mvc.perform(get(url).header("Authorization",admin).param("limit","101")).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/admin/customers/pending").header("Authorization",admin).param("afterId",String.valueOf(profile-1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)profile))
            .andExpect(jsonPath("$[0].pan").doesNotExist()).andExpect(jsonPath("$[0].aadhaar").doesNotExist());
        mvc.perform(post("/api/admin/customers/"+profile+"/kyc").header("Authorization",admin).contentType("application/json").content("{\"decision\":\"VERIFIED\"}")).andExpect(status().isOk());
        long a=id(mvc.perform(post("/api/accounts").header("Authorization",customer).contentType("application/json").content("{\"type\":\"SAVINGS\"}")).andExpect(status().isCreated()));

        mvc.perform(get("/api/admin/accounts/pending").header("Authorization",admin).param("status","ACTIVE").param("afterId",String.valueOf(a-1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)a))
            .andExpect(jsonPath("$[0].accountNumber").doesNotExist());
        long b=id(mvc.perform(post("/api/accounts").header("Authorization",customer).contentType("application/json").content("{\"type\":\"CURRENT\"}")).andExpect(status().isCreated()));
        String deposit="{\"accountId\":"+a+",\"amount\":1000}", withdraw="{\"accountId\":"+a+",\"amount\":100}";
        String key=UUID.randomUUID().toString();
        mvc.perform(post("/api/admin/cash/deposit").header("Authorization",customer).header("Idempotency-Key",key).contentType("application/json").content(deposit)).andExpect(status().isForbidden());
        for(int i=0;i<2;i++)mvc.perform(post("/api/admin/cash/deposit").header("Authorization",admin).header("Idempotency-Key",key).contentType("application/json").content(deposit)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/cash/withdraw").header("Authorization",admin).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(withdraw)).andExpect(status().isOk());
        String transfer="{\"sourceAccountId\":"+a+",\"destinationAccountId\":"+b+",\"amount\":300}";
        mvc.perform(post("/api/transactions/transfer").header("Authorization",customer).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(transfer)).andExpect(status().isOk());
        assertEquals(new BigDecimal("600.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,b));
        mvc.perform(get("/api/accounts/"+a+"/statement").header("Authorization",customer).param("from","2000-01-01T00:00:00Z").param("to","2199-01-01T00:00:00Z")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT transaction_id FROM ledger_entries WHERE account_id IN (?,?)) GROUP BY transaction_id HAVING SUM(amount)<>0 OR COUNT(*)<>2) x",Long.class,a,b));

        verifyMonitoring(admin,customer,a,b);
        long owner=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        long debit=id(mvc.perform(post("/api/admin/cards").header("Authorization",admin).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"ownerId\":"+owner+",\"accountId\":"+a+",\"type\":\"DEBIT\",\"dailyLimit\":500,\"creditLimit\":0}")).andExpect(status().isOk()));
        long credit=id(mvc.perform(post("/api/admin/cards").header("Authorization",admin).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"ownerId\":"+owner+",\"accountId\":"+a+",\"type\":\"CREDIT\",\"dailyLimit\":500,\"creditLimit\":1000}")).andExpect(status().isOk()));
        for(long card:new long[]{debit,credit})mvc.perform(post("/api/cards/"+card+"/activate").header("Authorization",customer).contentType("application/json").content("{\"pin\":\"4321\"}")).andExpect(status().isNoContent());
        String debitKey=UUID.randomUUID().toString();
        for(int i=0;i<2;i++)mvc.perform(post("/api/cards/"+debit+"/debit-purchases").header("Authorization",customer).header("Idempotency-Key",debitKey).contentType("application/json").content("{\"amount\":100,\"pin\":\"4321\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        assertEquals(new BigDecimal("500.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        mvc.perform(post("/api/cards/"+credit+"/credit-purchases").header("Authorization",customer).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("{\"amount\":200,\"pin\":\"4321\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        assertEquals(new BigDecimal("500.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        String repayKey=UUID.randomUUID().toString();
        for(int i=0;i<2;i++)mvc.perform(post("/api/cards/"+credit+"/credit-repayments").header("Authorization",customer).header("Idempotency-Key",repayKey).contentType("application/json").content("{\"amount\":150}")).andExpect(status().isOk());
        mvc.perform(get("/api/cards/"+credit).header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$.outstanding").value(50)).andExpect(jsonPath("$.availableCredit").value(950)).andExpect(jsonPath("$.pinHash").doesNotExist());
        assertEquals(new BigDecimal("350.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT transaction_id FROM ledger_entries WHERE account_id IN (?,?)) GROUP BY transaction_id HAVING SUM(amount)<>0 OR COUNT(*)<>2) x",Long.class,a,b));

        long adminId=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,adminEmail);
        var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        String policy=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO loan_product_policies(policy_version,loan_type,minimum_principal,maximum_principal,minimum_months,maximum_months,annual_rate,effective_from,effective_until_exclusive) VALUES (?,'PERSONAL',1000,10000,1,2,0,?,?)",policy,today,today.plusDays(1));
        jdbc.update("UPDATE loan_product_policies SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE policy_version=?",adminId,policy);
        String application="{\"accountId\":"+a+",\"type\":\"PERSONAL\",\"principal\":2000,\"tenureMonths\":2}";
        String loanKey=UUID.randomUUID().toString();

        mvc.perform(post("/api/loans/preview").header("Authorization",customer).contentType("application/json")
            .content("{\"type\":\"PERSONAL\",\"principal\":2000,\"tenureMonths\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.emi").value(1000.0));
        long loan=id(mvc.perform(post("/api/loans").header("Authorization",customer).header("Idempotency-Key",loanKey).contentType("application/json").content(application)).andExpect(status().isCreated()));

        mvc.perform(get("/api/admin/loans/pending").header("Authorization",admin).param("afterId",String.valueOf(loan-1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)loan))
            .andExpect(jsonPath("$[0].emi").isNumber());
        for (String resource : java.util.List.of("/api/cards", "/api/loans")) {
            mvc.perform(get(resource).header("Authorization", admin)).andExpect(status().isForbidden());
            mvc.perform(get(resource).header("Authorization", customer).param("limit","101")).andExpect(status().isBadRequest());
            mvc.perform(get(resource).header("Authorization", customer).param("afterId","-1")).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/cards").header("Authorization",customer).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value((int)debit))
            .andExpect(jsonPath("$[0].pinHash").doesNotExist())
            .andExpect(jsonPath("$[0].cardNumber").doesNotExist());
        mvc.perform(get("/api/cards").header("Authorization",customer).param("afterId",Long.toString(debit)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)credit));
        mvc.perform(get("/api/loans").header("Authorization",customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)loan));

        assertEquals(loan,id(mvc.perform(post("/api/loans").header("Authorization",customer).header("Idempotency-Key",loanKey).contentType("application/json").content(application)).andExpect(status().isCreated())));
        mvc.perform(post("/api/admin/loans/"+loan+"/approve").header("Authorization",customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/loans/"+loan+"/approve").header("Authorization",admin)).andExpect(status().isOk());
        for(int i=0;i<2;i++)mvc.perform(post("/api/admin/loans/"+loan+"/disburse").header("Authorization",admin)).andExpect(status().isOk());
        assertEquals(new BigDecimal("2350.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        mvc.perform(get("/api/loans/"+loan+"/installments").header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        String fdPolicy=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive,premature_penalty_points) VALUES (?,?,?,1.0000)",fdPolicy,today,today.plusDays(1));
        long rateCard=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,fdPolicy);
        jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,365,5.0000)",rateCard);
        jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",adminId,rateCard);
        String fdKey=UUID.randomUUID().toString(), fdRequest="{\"accountId\":"+a+",\"principal\":1000,\"tenureDays\":30}";

        String previewBody="{\"principal\":1000,\"tenureDays\":30}";
        mvc.perform(post("/api/fixed-deposits/preview").header("Authorization",admin).contentType("application/json").content(previewBody))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/fixed-deposits/preview").header("Authorization",customer).contentType("application/json").content(previewBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.annualRate").value(5.0)).andExpect(jsonPath("$.maturityAmount").isNumber());
        long fd=id(mvc.perform(post("/api/fixed-deposits").header("Authorization",customer).header("Idempotency-Key",fdKey).contentType("application/json").content(fdRequest)).andExpect(status().isCreated()));
        assertEquals(fd,id(mvc.perform(post("/api/fixed-deposits").header("Authorization",customer).header("Idempotency-Key",fdKey).contentType("application/json").content(fdRequest)).andExpect(status().isCreated())));
        assertEquals(new BigDecimal("1350.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));

        mvc.perform(get("/api/fixed-deposits/"+fd+"/closure-preview").header("Authorization",customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.penalty").value(0.0)).andExpect(jsonPath("$.payout").value(1000.0));
        assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,fd));
        for(int i=0;i<2;i++)mvc.perform(post("/api/fixed-deposits/"+fd+"/premature-closure").header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(1000));
        assertEquals("CLOSED_EARLY",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,fd));
        for(int n=1;n<=2;n++)for(int i=0;i<2;i++)mvc.perform(post("/api/loans/"+loan+"/installments/"+n+"/pay").header("Authorization",customer)).andExpect(status().isOk());
        mvc.perform(get("/api/loans/"+loan).header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        assertEquals(new BigDecimal("350.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT transaction_id FROM ledger_entries WHERE account_id IN (?,?)) GROUP BY transaction_id HAVING SUM(amount)<>0 OR COUNT(*)<>2) x",Long.class,a,b));

        long book=json.readTree(mvc.perform(post("/api/cheque-books").header("Authorization",customer).contentType("application/json").content("{\"accountId\":"+a+",\"leaves\":4}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("bookId").asLong();
        assertTrue(book>0);
        mvc.perform(post("/api/cheque-books/"+book+"/issue").header("Authorization",customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/cheque-books/"+book+"/issue").header("Authorization",admin)).andExpect(status().isNoContent());
        var leaves=jdbc.queryForList("SELECT id FROM cheques WHERE book_id=? ORDER BY id",Long.class,book);
        assertEquals(4,leaves.size());
        mvc.perform(get("/api/cheque-books").header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("ISSUED"));
        mvc.perform(get("/api/cheques").header("Authorization",customer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4));
        long cleared=leaves.get(0), insufficient=leaves.get(1), returned=leaves.get(2), stopped=leaves.get(3);
        for(long cheque:new long[]{cleared,insufficient,returned})mvc.perform(post("/api/cheques/"+cheque+"/present").header("Authorization",admin)).andExpect(status().isNoContent());

        mvc.perform(get("/api/admin/cheques/pending").header("Authorization",admin).param("afterId",String.valueOf(cleared-1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)cleared));
        for(int i=0;i<2;i++)mvc.perform(post("/api/cheques/"+cleared+"/clear").header("Authorization",admin).contentType("application/json").content("{\"amount\":100}")).andExpect(status().isOk());
        assertEquals(new BigDecimal("250.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        mvc.perform(post("/api/cheques/"+insufficient+"/clear").header("Authorization",admin).contentType("application/json").content("{\"amount\":251}")).andExpect(status().isConflict());
        for(int i=0;i<2;i++)mvc.perform(post("/api/cheques/"+returned+"/bounce").header("Authorization",admin)).andExpect(status().isNoContent());
        mvc.perform(post("/api/cheques/"+stopped+"/stop").header("Authorization",customer)).andExpect(status().isNoContent());
        mvc.perform(post("/api/cheques/"+stopped+"/present").header("Authorization",admin)).andExpect(status().isConflict());
        assertEquals(java.util.List.of("CLEARED","BOUNCED","BOUNCED","STOPPED"),jdbc.queryForList("SELECT status FROM cheques WHERE book_id=? ORDER BY id",String.class,book));
        assertEquals(new BigDecimal("250.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT transaction_id FROM ledger_entries WHERE account_id IN (?,?)) GROUP BY transaction_id HAVING SUM(amount)<>0 OR COUNT(*)<>2) x",Long.class,a,b));

        mvc.perform(post("/api/admin/cash/deposit").header("Authorization",admin).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("{\"accountId\":"+a+",\"amount\":1000}")).andExpect(status().isOk());
        long matured=id(mvc.perform(post("/api/fixed-deposits").header("Authorization",customer).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(fdRequest)).andExpect(status().isCreated()));
        var due=jdbc.queryForObject("SELECT matures_on FROM fixed_deposits WHERE id=?",java.time.LocalDate.class,matured);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->maturity.settle(owner,matured,due.minusDays(1)));
        var settlement=maturity.settle(owner,matured,due);
        assertEquals(settlement,maturity.settle(owner,matured,due.plusDays(1)));
        var opened=jdbc.queryForObject("SELECT opened_on FROM fixed_deposits WHERE id=?",java.time.LocalDate.class,matured);
        long quarterDays=java.time.temporal.ChronoUnit.DAYS.between(opened,opened.plusMonths(3));
        BigDecimal expectedPayout=new BigDecimal("1000").add(new BigDecimal("375").divide(BigDecimal.valueOf(quarterDays),2,java.math.RoundingMode.HALF_UP));
        assertEquals(expectedPayout,settlement.amount());
        assertEquals("REDEEMED",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,matured));
        assertEquals(new BigDecimal("250.00").add(expectedPayout),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        String recipientEmail=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role,enabled) VALUES (?,?,'CUSTOMER',true)",recipientEmail,new BCryptPasswordEncoder(12).encode(PASSWORD));
        String recipient=login(recipientEmail);
        long recipientProfile=id(mvc.perform(post("/api/customers/me").header("Authorization",recipient).contentType("application/json")
            .content("{\"fullName\":\"Test Customer\",\"dateOfBirth\":\"1990-01-01\",\"phone\":\"8888888888\",\"address\":\"Test\",\"pan\":\"BBBBB0000B\",\"aadhaar\":\"300000000000\"}")).andExpect(status().isCreated()));
        mvc.perform(post("/api/admin/customers/"+recipientProfile+"/kyc").header("Authorization",admin).contentType("application/json").content("{\"decision\":\"VERIFIED\"}")).andExpect(status().isOk());
        long target=id(mvc.perform(post("/api/accounts").header("Authorization",recipient).contentType("application/json").content("{\"type\":\"SAVINGS\"}")).andExpect(status().isCreated()));
        String number=jdbc.queryForObject("SELECT account_number FROM bank_accounts WHERE id=?",String.class,target);
        String byNumber=json.writeValueAsString(java.util.Map.of("sourceAccountId",a,"destinationAccountNumber",number,"amount",1));
        String paymentKey=UUID.randomUUID().toString();
        var before=jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target);
        String lookup="/api/transactions/transfer-status";
        mvc.perform(post(lookup).header("Authorization",customer).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isNotFound());
        String recovery="/api/transactions/transfer-recovery";
        mvc.perform(post(recovery).header("Authorization",customer).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isOk()).andExpect(jsonPath("$.key").value(paymentKey));
        String newLogin=login(email);
        mvc.perform(get(recovery).header("Authorization",newLogin)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].key").value(paymentKey)).andExpect(jsonPath("$[0].amount").value("1.00"));
        mvc.perform(post(recovery).header("Authorization",newLogin).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(byNumber)).andExpect(status().isOk()).andExpect(jsonPath("$.key").value(paymentKey));
        mvc.perform(get(recovery).header("Authorization",recipient)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(recovery).header("Authorization",admin)).andExpect(status().isForbidden());
        mvc.perform(get(recovery)).andExpect(status().isUnauthorized());
        mvc.perform(post(recovery+"/acknowledge").header("Authorization",customer).header("Idempotency-Key",paymentKey))
            .andExpect(status().isNotFound());
        // A genuinely expired signed token cannot recover or send a payment.
        var expiredAt=java.time.Instant.now().minusSeconds(120);
        var expiredClaims=org.springframework.security.oauth2.jwt.JwtClaimsSet.builder().issuer("bank-new-service")
            .subject(Long.toString(owner)).issuedAt(expiredAt.minusSeconds(900)).expiresAt(expiredAt)
            .claim("roles",java.util.List.of("CUSTOMER")).build();
        String expired="Bearer "+encoder.encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(
            org.springframework.security.oauth2.jwt.JwsHeader.with(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build(),expiredClaims)).getTokenValue();
        mvc.perform(get(recovery).header("Authorization",expired)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",expired).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isUnauthorized());
        long paymentId=0;
        for(int i=0;i<2;i++){
            long id=json.readTree(mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",customer)
                .header("Idempotency-Key",paymentKey).contentType("application/json").content(byNumber))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("transactionId").asLong();
            assertTrue(id>0);
            if(i==0) paymentId=id; else assertEquals(paymentId,id);
        }
        var sourceAfter=jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a);
        var targetAfter=jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target);
        String decimalBody=json.writeValueAsString(java.util.Map.of("sourceAccountId",a,"destinationAccountNumber",number,"amount","1.00"));
        for(int i=0;i<2;i++){
            var recovered=json.readTree(mvc.perform(post(lookup).header("Authorization",customer)
                .header("Idempotency-Key",paymentKey).contentType("application/json").content(decimalBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertEquals(1,recovered.size());
            assertEquals(paymentId,recovered.get("transactionId").asLong());
        }
        mvc.perform(post(lookup).header("Authorization",customer).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(byNumber)).andExpect(status().isNotFound());
        String wrongAmount=json.writeValueAsString(java.util.Map.of("sourceAccountId",a,"destinationAccountNumber",number,"amount",2));
        mvc.perform(post(lookup).header("Authorization",customer).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(wrongAmount)).andExpect(status().isNotFound());
        String otherNumber=jdbc.queryForObject("SELECT account_number FROM bank_accounts WHERE id=?",String.class,b);
        String wrongTarget=json.writeValueAsString(java.util.Map.of("sourceAccountId",a,"destinationAccountNumber",otherNumber,"amount",1));
        mvc.perform(post(lookup).header("Authorization",customer).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(wrongTarget)).andExpect(status().isNotFound());
        mvc.perform(post(lookup).header("Authorization",customer).header("Idempotency-Key","invalid key")
            .contentType("application/json").content(wrongTarget)).andExpect(status().isBadRequest());
        mvc.perform(post(lookup).header("Authorization",recipient).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isNotFound());
        mvc.perform(post(lookup).header("Authorization",admin).header("Idempotency-Key",paymentKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isForbidden());
        mvc.perform(post(lookup).contentType("application/json").header("Idempotency-Key",paymentKey)
            .content(byNumber)).andExpect(status().isUnauthorized());
        mvc.perform(post(lookup).header("Authorization",customer).contentType("application/json").content(byNumber))
            .andExpect(status().isBadRequest());
        assertEquals(sourceAfter,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(targetAfter,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,paymentId));
        mvc.perform(post(recovery+"/cancel").header("Authorization",customer).header("Idempotency-Key",paymentKey))
            .andExpect(status().isConflict());
        mvc.perform(post(recovery+"/acknowledge").header("Authorization",recipient).header("Idempotency-Key",paymentKey))
            .andExpect(status().isNotFound());
        for(int i=0;i<2;i++)mvc.perform(post(recovery+"/acknowledge").header("Authorization",newLogin).header("Idempotency-Key",paymentKey))
            .andExpect(status().isNoContent());
        String cancelledKey=UUID.randomUUID().toString();
        mvc.perform(post(recovery).header("Authorization",newLogin).header("Idempotency-Key",cancelledKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isOk()).andExpect(jsonPath("$.key").value(cancelledKey));
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",newLogin)
            .header("Idempotency-Key",cancelledKey).contentType("application/json").content(wrongAmount)).andExpect(status().isConflict());
        for(int i=0;i<2;i++)mvc.perform(post(recovery+"/cancel").header("Authorization",newLogin).header("Idempotency-Key",cancelledKey))
            .andExpect(status().isNoContent());
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",newLogin)
            .header("Idempotency-Key",cancelledKey).contentType("application/json").content(byNumber)).andExpect(status().isConflict());
        mvc.perform(get(recovery).header("Authorization",newLogin)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertEquals(sourceAfter,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(targetAfter,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
        // Verify transactional audit metadata and idempotent redaction without removing key fences.
        long recoveredId=jdbc.queryForObject("SELECT id FROM transfer_recovery WHERE user_id=? AND idempotency_key=?",Long.class,owner,paymentKey);
        long cancelledId=jdbc.queryForObject("SELECT id FROM transfer_recovery WHERE user_id=? AND idempotency_key=?",Long.class,owner,cancelledKey);
        assertEquals(java.util.List.of("RECOVERY_PREPARED","RECOVERY_ACKNOWLEDGED"),jdbc.queryForList(
            "SELECT action_code FROM audit_events WHERE resource_type='TRANSFER_RECOVERY' AND resource_id=? ORDER BY id",String.class,recoveredId));
        assertEquals(java.util.List.of("RECOVERY_PREPARED","RECOVERY_CANCELLED"),jdbc.queryForList(
            "SELECT action_code FROM audit_events WHERE resource_type='TRANSFER_RECOVERY' AND resource_id=? ORDER BY id",String.class,cancelledId));
        String redact="/api/admin/transfer-recovery/redact";
        mvc.perform(post(redact).header("Authorization",customer)).andExpect(status().isForbidden());
        mvc.perform(post(redact)).andExpect(status().isUnauthorized());
        mvc.perform(post(redact).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.redacted").value(0));
        jdbc.update("UPDATE transfer_recovery SET closed_at=TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP(6)) WHERE id IN (?,?)",recoveredId,cancelledId);
        String openKey=UUID.randomUUID().toString();
        mvc.perform(post(recovery).header("Authorization",newLogin).header("Idempotency-Key",openKey)
            .contentType("application/json").content(byNumber)).andExpect(status().isOk());
        mvc.perform(post(redact).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.redacted").value(2));
        mvc.perform(post(redact).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.redacted").value(0));
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transfer_recovery WHERE id IN (?,?) AND amount IS NULL AND destination_number IS NULL AND redacted_at IS NOT NULL",Long.class,recoveredId,cancelledId));
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='RECOVERY_REDACTED' AND resource_type='TRANSFER_RECOVERY' AND resource_id IN (?,?)",Long.class,adminId,recoveredId,cancelledId));
        mvc.perform(get(recovery).header("Authorization",newLogin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].key").value(openKey))
            .andExpect(jsonPath("$[0].amount").value("1.00"));
        mvc.perform(post(recovery+"/cancel").header("Authorization",newLogin).header("Idempotency-Key",openKey)).andExpect(status().isNoContent());
        mvc.perform(post(recovery+"/cancel").header("Authorization",newLogin).header("Idempotency-Key",cancelledKey)).andExpect(status().isNoContent());
        mvc.perform(post(recovery+"/acknowledge").header("Authorization",newLogin).header("Idempotency-Key",paymentKey)).andExpect(status().isNoContent());
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",newLogin)
            .header("Idempotency-Key",cancelledKey).contentType("application/json").content(byNumber)).andExpect(status().isConflict());
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",newLogin)
            .header("Idempotency-Key",paymentKey).contentType("application/json").content(wrongAmount)).andExpect(status().isConflict());
        var replay=json.readTree(mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",newLogin)
            .header("Idempotency-Key",paymentKey).contentType("application/json").content(byNumber))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(paymentId,replay.get("transactionId").asLong());
        assertEquals(sourceAfter,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
        assertEquals(before.add(BigDecimal.ONE),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",admin)
            .header("Idempotency-Key",paymentKey).contentType("application/json").content(byNumber)).andExpect(status().isForbidden());

        mvc.perform(post("/api/transactions/transfer-by-number").header("Authorization",recipient)
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(byNumber)).andExpect(status().isNotFound());
        String cardPath="/api/cards/"+debit;
        mvc.perform(post(cardPath+"/pin").header("Authorization",customer).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("currentPin","0000","pin","1234")))).andExpect(status().isForbidden());
        assertEquals(1,jdbc.queryForObject("SELECT failed_pin_attempts FROM bank_cards WHERE id=?",Integer.class,debit));
        mvc.perform(post(cardPath+"/pin").header("Authorization",customer).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("currentPin","4321","pin","1234")))).andExpect(status().isNoContent());
        mvc.perform(post(cardPath+"/daily-limit").header("Authorization",customer).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("currentPin","1234","dailyLimit",400)))).andExpect(status().isNoContent());
        mvc.perform(post(cardPath+"/daily-limit").header("Authorization",customer).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("currentPin","1234","dailyLimit",600)))).andExpect(status().isConflict());
        assertEquals(new BigDecimal("400.00"),jdbc.queryForObject("SELECT daily_limit FROM bank_cards WHERE id=?",BigDecimal.class,debit));
        // Reconcile both accounts from their complete posting history (opened at zero).
        for(long account:new long[]{a,b,target}){
            BigDecimal balance=jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account);
            BigDecimal postings=jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM ledger_entries WHERE account_id=?",BigDecimal.class,account);
            assertEquals(0,balance.compareTo(postings));
        }
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT transaction_id FROM ledger_entries WHERE account_id IN (?,?)) GROUP BY transaction_id HAVING SUM(amount)<>0 OR COUNT(*)<>2) x",Long.class,a,b));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM loan_installments WHERE loan_id=? AND status<>'PAID'",Long.class,loan));
        assertEquals(0,new BigDecimal("2000.00").compareTo(jdbc.queryForObject("SELECT SUM(principal) FROM loan_installments WHERE loan_id=? AND status='PAID'",BigDecimal.class,loan)));
        assertTrue(reconciliation.differences(credit-1,1).stream().noneMatch(d->d.cardId()==credit));
        assertEquals(0,new BigDecimal("50.00").compareTo(jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,credit)));
        // Committed fixtures intentionally remain in the disposable CI database.
    }
    private void verifyMonitoring(String admin,String customer,long a,long b) throws Exception {
        String accounts="/api/admin/monitoring/accounts", transactions="/api/admin/monitoring/transactions";
        for(String endpoint:java.util.List.of(accounts,transactions)){
            mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
            mvc.perform(get(endpoint).header("Authorization",customer)).andExpect(status().isForbidden());
            mvc.perform(get(endpoint).header("Authorization",admin).param("limit","101")).andExpect(status().isBadRequest());
            mvc.perform(get(endpoint).header("Authorization",admin).param("afterId","-1")).andExpect(status().isBadRequest());
        }
        mvc.perform(get(accounts).header("Authorization",admin).param("afterId",Long.toString(a-1)).param("limit","1"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value((int)a))
            .andExpect(jsonPath("$[0].recordedBalance").value("600.00")).andExpect(jsonPath("$[0].difference").value("0.00"))
            .andExpect(jsonPath("$[0].status").value("MATCHED")).andExpect(jsonPath("$[0].accountNumber").doesNotExist());
        mvc.perform(get(accounts).header("Authorization",admin).param("afterId",Long.toString(a)).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)b));
        long tx=jdbc.queryForObject("SELECT MAX(transaction_id) FROM ledger_entries WHERE account_id=?",Long.class,b);
        mvc.perform(get(transactions).header("Authorization",admin).param("afterId",Long.toString(tx-1)).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value((int)tx))
            .andExpect(jsonPath("$[0].postingCount").value(2)).andExpect(jsonPath("$[0].netAmount").value("0.00"))
            .andExpect(jsonPath("$[0].debitTotal").value("300.00")).andExpect(jsonPath("$[0].status").value("MATCHED"))
            .andExpect(jsonPath("$[0].idempotencyKey").doesNotExist());
        // A synthetic request with no postings is a discrepancy rather than a false match.
        String incompleteKey=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) SELECT user_id,?,? FROM transaction_requests WHERE id=?",
            incompleteKey,"0".repeat(64),tx);
        long incomplete=jdbc.queryForObject("SELECT id FROM transaction_requests WHERE idempotency_key=?",Long.class,incompleteKey);
        try {
            mvc.perform(get(transactions).header("Authorization",admin).param("afterId",Long.toString(incomplete-1)).param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].postingCount").value(0))
                .andExpect(jsonPath("$[0].status").value("DISCREPANCY"));
        } finally { jdbc.update("DELETE FROM transaction_requests WHERE id=?",incomplete); }
        // Simulate a balance discrepancy only in the disposable integration database.
        jdbc.update("UPDATE bank_accounts SET balance=balance+0.01 WHERE id=?",a);
        try {
            mvc.perform(get(accounts).header("Authorization",admin).param("afterId",Long.toString(a-1)).param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].difference").value("0.01"))
                .andExpect(jsonPath("$[0].status").value("DISCREPANCY"));
        } finally { jdbc.update("UPDATE bank_accounts SET balance=balance-0.01 WHERE id=?",a); }
        mvc.perform(get("/api/admin/audit-events").header("Authorization",admin).param("action","LEDGER_POSTED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("LEDGER_POSTED"));
        mvc.perform(get("/api/admin/fraud-alerts").header("Authorization",admin).param("status","OPEN"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/admin/fraud-alerts").header("Authorization",admin).param("status","INVALID"))
            .andExpect(status().isBadRequest());
    }
}
