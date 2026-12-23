package com.gestorfinances.app.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.gestorfinances.app.data.repository.RepositoryTestSupport
import com.gestorfinances.app.data.repository.TripAnalysisRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MigrationTest {
    @Test
    fun `v24 keeps existing plans and templates without opting in`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            createV19(driver)
            GestorDatabase.Schema.migrate(driver, 19, 23)
            val at = "2026-01-01T00:00:00Z"
            listOf(
                "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('b','Bank',0,'bank','personal','$at','$at')",
                "INSERT INTO templates(id,type,account_id,amount_cents,frequency,next_due_date,created_at,updated_at) VALUES ('t','expense','b',500,'weekly','2026-01-01','$at','$at')",
                "INSERT INTO budgets(id,scope,period,limit_amount_cents,created_at,updated_at,archived_at) VALUES ('p','overall_month','monthly',700,'$at','$at','$at')",
                "INSERT INTO budget_versions(budget_id,from_month,limit_amount_cents,include_trip_expenses) VALUES ('p','2026-01',600,0)",
            ).forEach { driver.execute(null, it, 0) }
            GestorDatabase.Schema.migrate(driver, 23, 24)
            assertEquals("24", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
            assertEquals("700", driver.selectString("SELECT limit_amount_cents FROM budgets WHERE archived_at IS NOT NULL AND saving_target_cents IS NULL"))
            assertEquals("600", driver.selectString("SELECT limit_amount_cents FROM budget_versions WHERE include_trip_expenses=0 AND saving_target_cents IS NULL"))
            assertEquals("500", driver.selectString("SELECT amount_cents FROM templates WHERE expected_refund_cents IS NULL"))
            // An expected refund belongs to an expense, and a saving target is never negative.
            driver.execute(null, "UPDATE templates SET expected_refund_cents=300", 0)
            listOf(
                "UPDATE templates SET type='income'",
                "UPDATE budgets SET saving_target_cents=-1",
                "UPDATE budget_versions SET saving_target_cents=-1",
            ).forEach { sql ->
                assertTrue(sql, runCatching { driver.execute(null, sql, 0) }.isFailure)
            }
        }
    }


    // v23 counts a refund on its expense's date: the month the money came back in no longer shows
    // a negative expense, and the expense's own month shows what it ended up costing.
    @Test
    fun `v22 to v23 migration dates a refund on its expense`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 19, 22)
        driver.execute(null, "COMMIT", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('bank','Bank',100000,'bank','personal','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,expense_funding,created_at,updated_at) VALUES ('shoes','expense',8000,'2026-01-20','bank','Shoes','owner','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,refunds_expense_id,created_at,updated_at) VALUES ('back','refund',3000,'2026-02-05','bank','shoes','$at','$at')",
        ).forEach { driver.execute(null, it, 0) }
        val byMonth = "SELECT substr(date, 1, 7), SUM(amount_cents) FROM v_actual_expense GROUP BY 1 ORDER BY 1"
        assertEquals(listOf(listOf("2026-01", "8000"), listOf("2026-02", "-3000")), driver.selectRows(byMonth, 2))
        val balance = "SELECT current_balance_cents FROM v_account_balance WHERE account_id = 'bank'"
        val balanceBefore = driver.selectString(balance)

        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 22, 23)
        driver.execute(null, "COMMIT", 0)

        assertEquals("23", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(listOf(listOf("2026-01", "5000")), driver.selectRows(byMonth, 2))
        assertEquals(balanceBefore, driver.selectString(balance))
    }

    // v22 gives the monthly plan a history. It had none, so the monthly budgets in use start out
    // applying to every month, while yearly, trip and archived budgets, and those of an archived
    // category, get no version.
    @Test
    fun `v21 to v22 migration seeds a version for each monthly budget in use`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 19, 21)
        driver.execute(null, "COMMIT", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO categories(id,name,kind,nature,display_order,created_at,updated_at) VALUES ('food','Food','expense','variable',0,'$at','$at')",
            "INSERT INTO categories(id,name,kind,nature,display_order,created_at,updated_at,archived_at) VALUES ('gone','Gone','expense','variable',1,'$at','$at','$at')",
            "INSERT INTO trips(id,name,type,start_date,created_at,updated_at) VALUES ('rome','Rome','trip','2026-02-01','$at','$at')",
            "INSERT INTO budgets(id,scope,category_id,trip_id,period,limit_amount_cents,include_trip_expenses,include_extraordinary_expenses,created_at,updated_at,archived_at) VALUES " +
                "('overall','overall_month',NULL,NULL,'monthly',100000,0,1,'$at','$at',NULL)," +
                "('food-month','category','food',NULL,'monthly',30000,0,1,'$at','$at',NULL)," +
                "('food-old','category','food',NULL,'monthly',20000,1,1,'$at','$at','$at')," +
                "('gone-month','category','gone',NULL,'monthly',15000,1,1,'$at','$at',NULL)," +
                "('food-year','category','food',NULL,'yearly',400000,1,1,'$at','$at',NULL)," +
                "('rome-trip','trip',NULL,'rome','one_off',80000,1,1,'$at','$at',NULL)",
        ).forEach { driver.execute(null, it, 0) }
        val budgetsSql = "SELECT id, limit_amount_cents, archived_at FROM budgets ORDER BY id"
        val budgetsBefore = driver.selectRows(budgetsSql, 3)

        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 21, 22)
        driver.execute(null, "COMMIT", 0)

        assertEquals("22", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(budgetsBefore, driver.selectRows(budgetsSql, 3))
        assertEquals(
            listOf(listOf("food-month", "0001-01", "food", "30000", "0"), listOf("overall", "0001-01", null, "100000", "0")),
            driver.selectRows("SELECT budget_id, from_month, category_id, limit_amount_cents, include_trip_expenses FROM budget_versions ORDER BY budget_id", 5),
        )
    }

    // Regression: the v20 movement summary inferred a payer from a split whose owner line is 0 and
    // one person's is the whole amount, so an expense the owner paid entirely for Laura showed as
    // paid by her. v21 only replaces the view: rows and every canonical figure stay the same.
    @Test
    fun `v20 to v21 migration reads the payer only from payer_person_id`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 19, 20)
        driver.execute(null, "COMMIT", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO people(id,name,created_at,updated_at) VALUES ('laura','Laura','$at','$at')",
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('bank','Bank',100000,'bank','personal','$at','$at')",
            // The owner paid 30 EUR entirely for Laura.
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,expense_funding,created_at,updated_at) VALUES ('for-laura','expense',3000,'2026-02-01','bank','Gift','owner','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('for-laura-split','for-laura','exact','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at) VALUES ('fl-user','for-laura-split','user',NULL,0,'$at','$at'),('fl-laura','for-laura-split','person','laura',3000,'$at','$at')",
            // Laura paid 15 EUR the owner owes her.
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,payer_person_id,created_at,updated_at) VALUES ('laura-paid','expense',1500,'2026-02-02',NULL,'Cinema','laura','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('laura-paid-split','laura-paid','exact','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at) VALUES ('lp-user','laura-paid-split','user',NULL,1500,'$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,created_at,updated_at) VALUES ('pay','income',50000,'2026-02-03','bank','Salary','$at','$at')",
        ).forEach { driver.execute(null, it, 0) }
        val payerSql = "SELECT id, paid_by_person_name FROM v_movement_summary WHERE id IN ('for-laura','laura-paid') ORDER BY id"
        assertEquals(listOf(listOf("for-laura", "Laura"), listOf("laura-paid", "Laura")), driver.selectRows(payerSql, 2))
        val rowsSql = "SELECT (SELECT COUNT(*) FROM movements), (SELECT COUNT(*) FROM splits), (SELECT COUNT(*) FROM split_lines)"
        val rowsBefore = driver.selectRows(rowsSql, 3)
        val before = FINANCE_FIGURES.associateWith { (sql, columns) -> driver.selectRows(sql, columns) }

        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 20, 21)
        driver.execute(null, "COMMIT", 0)

        assertEquals("21", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(listOf(listOf("for-laura", null), listOf("laura-paid", "Laura")), driver.selectRows(payerSql, 2))
        assertEquals(rowsBefore, driver.selectRows(rowsSql, 3))
        FINANCE_FIGURES.forEach { query -> assertEquals(query.first, before.getValue(query), driver.selectRows(query.first, query.second)) }
        // Laura owes the 30 EUR gift and is owed the 15 EUR cinema.
        assertEquals(1_500L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='laura'"))
    }

    @Test
    fun `v19 to v20 migration turns expenses other people paid into movements without changing any balance`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO people(id,name,created_at,updated_at) VALUES ('alba','Alba','$at','$at'),('biel','Biel','$at','$at'),('cesc','Cesc','$at','$at')",
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('bank','Bank',100000,'bank','personal','$at','$at'),('joint','Joint',50000,'bank','personal','$at','$at')",
            "INSERT INTO account_members(id,account_id,participant_kind,person_id,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('jm-owner','joint','user',NULL,5000,5000,'$at','$at'),('jm-alba','joint','person','alba',5000,5000,'$at','$at')",
            "UPDATE accounts SET ownership_kind='shared' WHERE id='joint'",
            "INSERT INTO categories(id,name,kind,nature,display_order,created_at,updated_at) VALUES ('food','Food','expense','variable',0,'$at','$at'),('salary','Salary','income','fixed',1,'$at','$at')",
            "INSERT INTO trips(id,name,type,start_date,created_at,updated_at) VALUES ('rome','Rome','trip','2026-02-01','$at','$at')",
            "INSERT INTO tags(id,name,created_at,updated_at) VALUES ('dinner','Dinner','$at','$at')",
            "INSERT INTO templates(id,type,amount_cents,account_id,frequency,next_due_date,created_at,updated_at) VALUES ('rent-t','expense',70000,'bank','monthly','2026-03-01','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,category_id,template_id,expense_funding,created_at,updated_at) VALUES ('rent','expense',70000,'2026-02-01','bank','Rent','food','rent-t','owner','$at','$at'),('groceries','expense',6000,'2026-02-02','bank','Groceries','food',NULL,'owner','$at','$at'),('gift','expense',3000,'2026-02-03','bank','Gift for Biel',NULL,NULL,'owner','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,category_id,created_at,updated_at) VALUES ('pay','income',250000,'2026-02-01','bank','salary','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,refunds_expense_id,actual_refund_cents,created_at,updated_at) VALUES ('refund','refund',1000,'2026-02-05','bank','groceries',1000,'$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,person_id,settlement_direction,settlement_scope,created_at,updated_at) VALUES ('biel-pays','settlement',500,'2026-02-06','bank','biel','person_to_user','all','$at','$at'),('pay-cesc','settlement',700,'2026-02-07','bank','cesc','user_to_person','all','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('groceries-split','groceries','exact','$at','$at'),('gift-split','gift','exact','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at) VALUES ('g-user','groceries-split','user',NULL,2000,'$at','$at'),('g-alba','groceries-split','person','alba',2000,'$at','$at'),('g-biel','groceries-split','person','biel',2000,'$at','$at'),('gift-user','gift-split','user',NULL,0,'$at','$at'),('gift-biel','gift-split','person','biel',3000,'$at','$at')",
            // A shared-account expense names its split, which is written after it in one transaction.
            "BEGIN",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,expense_funding,shared_split_id,created_at,updated_at) VALUES ('joint-shop','expense',4000,'2026-02-08','joint','Joint shop','shared_account','joint-split','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('joint-split','joint-shop','percentage','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,owed_percent,created_at,updated_at) VALUES ('j-user','joint-split','user',NULL,2000,50.0,'$at','$at'),('j-alba','joint-split','person','alba',2000,50.0,'$at','$at')",
            "COMMIT",
            // Expenses other people paid: simple, the owner owing only part, archived, with an
            // archived owner line, on a trip with a tag, and the archived side of a payer switch.
            "INSERT INTO splits(id,movement_id,payer_person_id,entry_method,total_amount_cents,date,description,category_id,trip_id,tag_id,created_at,updated_at,archived_at) VALUES ('ext-simple',NULL,'alba','exact',1500,'2026-02-10','Cinema',NULL,NULL,NULL,'$at','2026-02-10T10:00:00Z',NULL),('ext-partial',NULL,'biel','exact',9000,'2026-02-11','Dinner',NULL,NULL,NULL,'$at','$at',NULL),('ext-archived',NULL,'alba','exact',700,'2026-02-12','Taxi',NULL,NULL,NULL,'$at','$at','2026-02-13T00:00:00Z'),('ext-line-archived',NULL,'cesc','exact',300,'2026-02-14','Coffee',NULL,NULL,NULL,'$at','$at',NULL),('ext-trip',NULL,'cesc','exact',4200,'2026-02-15','Trattoria','food','rome','dinner','$at','$at',NULL),('ext-switched',NULL,'biel','exact',2500,'2026-02-16','Tickets',NULL,NULL,NULL,'$at','$at','2026-02-17T00:00:00Z')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at,archived_at) VALUES ('es-user','ext-simple','user',NULL,1500,'$at','$at',NULL),('ep-user','ext-partial','user',NULL,3000,'$at','$at',NULL),('ep-cesc','ext-partial','person','cesc',6000,'$at','$at',NULL),('ea-user','ext-archived','user',NULL,700,'$at','$at','2026-02-13T00:00:00Z'),('el-user','ext-line-archived','user',NULL,300,'$at','$at','2026-02-14T01:00:00Z'),('et-user','ext-trip','user',NULL,4200,'$at','$at',NULL),('ew-user','ext-switched','user',NULL,2500,'$at','$at','2026-02-17T00:00:00Z')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,name,expense_funding,created_at,updated_at) VALUES ('switched','expense',2500,'2026-02-16','bank','Tickets','owner','2026-02-17T00:00:00Z','2026-02-17T00:00:00Z')",
        ).forEach { driver.execute(null, it, 0) }
        val before = FINANCE_FIGURES.associateWith { (sql, columns) -> driver.selectRows(sql, columns) }

        // Android runs a migration inside the open helper's transaction.
        driver.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(driver, 19, 20)
        driver.execute(null, "COMMIT", 0)

        assertEquals("20", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM pragma_foreign_key_check"))
        FINANCE_FIGURES.forEach { query -> assertEquals(query.first, before.getValue(query), driver.selectRows(query.first, query.second)) }
        // The v19 figures, stated once so a wrong fixture cannot pass by agreeing with itself.
        assertEquals(269_300L, driver.selectLong("SELECT current_balance_cents FROM v_account_balance WHERE account_id='bank'"))
        assertEquals(46_000L, driver.selectLong("SELECT current_balance_cents FROM v_account_balance WHERE account_id='joint'"))
        assertEquals(500L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='alba'"))
        assertEquals(1_500L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='biel'"))
        assertEquals(-3_500L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='cesc'"))
        assertEquals(84_200L, driver.selectLong("SELECT SUM(amount_cents) FROM v_actual_expense"))
        assertEquals(4_200L, driver.selectLong("SELECT total_actual_cents FROM v_trip_actual_total WHERE trip_id='rome'"))
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM v_account_flow WHERE movement_id LIKE 'ext-%'"))

        // Each standalone split is now an expense with the split's id, payer, and metadata.
        assertEquals(6L, driver.selectLong("SELECT COUNT(*) FROM movements WHERE payer_person_id IS NOT NULL AND account_id IS NULL AND type='expense'"))
        assertEquals(
            "2026-02-15|4200|Trattoria|food|rome|dinner|cesc|2026-01-01T00:00:00Z",
            driver.selectString("SELECT date||'|'||amount_cents||'|'||name||'|'||category_id||'|'||trip_id||'|'||tag_id||'|'||payer_person_id||'|'||created_at FROM movements WHERE id='ext-trip'"),
        )
        assertEquals("2026-02-10T10:00:00Z", driver.selectString("SELECT updated_at FROM movements WHERE id='ext-simple'"))
        assertEquals("2026-02-13T00:00:00Z", driver.selectString("SELECT archived_at FROM movements WHERE id='ext-archived'"))
        assertEquals("ext-partial", driver.selectString("SELECT movement_id FROM splits WHERE id='ext-partial'"))
        assertEquals(6_000L, driver.selectLong("SELECT owed_amount_cents FROM split_lines WHERE id='ep-cesc'"))
        assertEquals(14L, driver.selectLong("SELECT COUNT(*) FROM split_lines"))
        // The ledger reads it as an expense the person paid, with the owner's share.
        assertEquals(
            "expense|person|Biel|3000|0",
            driver.selectString("SELECT type||'|'||financing_kind||'|'||paid_by_person_name||'|'||user_share_cents||'|'||is_shared FROM v_movement_summary WHERE id='ext-partial'"),
        )
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM v_movement_summary WHERE type='external_expense'"))

        // Integrity rules survive the rebuild: the shared-account expense keeps its split and the
        // trigger still guards it, and a person-paid expense cannot also name an account.
        assertEquals("joint-split", driver.selectString("SELECT shared_split_id FROM movements WHERE id='joint-shop'"))
        assertFails { driver.execute(null, "UPDATE splits SET archived_at='$at' WHERE id='joint-split'", 0) }
        assertFails {
            driver.execute(null, "INSERT INTO movements(id,type,amount_cents,date,account_id,payer_person_id,created_at,updated_at) VALUES ('bad','expense',100,'2026-03-01','bank','alba','$at','$at')", 0)
        }
    }

    @Test
    fun `v18 to v19 migration gives an allocated income the owner's share`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        // v18's movement summary gave only expenses a share, and nothing else changed.
        driver.execute(null, "DROP VIEW v_movement_summary", 0)
        driver.execute(null, "UPDATE meta SET value='18' WHERE key='schema_version'", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO people(id,name,created_at,updated_at) VALUES ('person','Alba','$at','$at')",
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('personal','Personal',10000,'bank','personal','$at','$at'),('shared','Shared',10000,'bank','personal','$at','$at')",
            "INSERT INTO account_members(id,account_id,participant_kind,person_id,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('owner','shared','user',NULL,5000,5000,'$at','$at'),('member','shared','person','person',5000,5000,'$at','$at')",
            "UPDATE accounts SET ownership_kind='shared' WHERE id='shared'",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,created_at,updated_at) VALUES ('income','income',3000,'2026-01-03','shared','$at','$at'),('salary','income',2000,'2026-01-04','personal','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('income-split','income','exact','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at) VALUES ('income-user','income-split','user',NULL,1200,'$at','$at'),('income-person','income-split','person','person',1800,'$at','$at')",
        ).forEach { driver.execute(null, it, 0) }

        GestorDatabase.Schema.migrate(driver, 18, 19)

        assertEquals("19", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(1_200L, driver.selectLong("SELECT user_share_cents FROM v_movement_summary WHERE id='income'"))
        assertEquals(-1L, driver.selectLong("SELECT user_share_cents FROM v_movement_summary WHERE id='salary'"))
    }

    @Test
    fun `v17 to v18 migration lets a contribution row say which way its money moved`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        // v17's movement summary had no direction column, and nothing else changed.
        driver.execute(null, "DROP VIEW v_movement_summary", 0)
        driver.execute(null, "UPDATE meta SET value='17' WHERE key='schema_version'", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO people(id,name,created_at,updated_at) VALUES ('person','Alba','$at','$at')",
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('personal','Personal',10000,'bank','personal','$at','$at'),('shared','Shared',10000,'bank','personal','$at','$at')",
            "INSERT INTO account_members(id,account_id,participant_kind,person_id,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('owner','shared','user',NULL,5000,5000,'$at','$at'),('member','shared','person','person',5000,5000,'$at','$at')",
            "UPDATE accounts SET ownership_kind='shared' WHERE id='shared'",
            "INSERT INTO account_contributions(id,shared_account_id,direction,contributor_kind,person_id,source_account_id,amount_cents,date,created_at,updated_at) VALUES ('withdrawal','shared','out','user',NULL,'personal',500,'2026-01-04','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,created_at,updated_at) VALUES ('income','income',3000,'2026-01-03','personal','$at','$at')",
        ).forEach { driver.execute(null, it, 0) }

        GestorDatabase.Schema.migrate(driver, 17, 18)

        assertEquals("18", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals("out", driver.selectString("SELECT contribution_direction FROM v_movement_summary WHERE id='withdrawal'"))
        assertNull(driver.selectString("SELECT contribution_direction FROM v_movement_summary WHERE id='income'"))
    }

    @Test
    fun `v16 to v17 migration lets money leave a shared account and stops income allocations becoming debt`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        // v16 views: contributions only ever entered, income was whole, and debt read split lines
        // from any movement. v_account_flow is recreated under its own name, so its dependents
        // stay valid when the column it would otherwise name is dropped.
        driver.execute(null, "DROP VIEW v_account_flow", 0)
        driver.execute(null, """
            CREATE VIEW v_account_flow AS
            SELECT account_id,date,id AS movement_id,
              CASE type WHEN 'income' THEN amount_cents WHEN 'refund' THEN amount_cents
                WHEN 'expense' THEN -amount_cents WHEN 'transfer' THEN -amount_cents
                WHEN 'settlement' THEN CASE settlement_direction WHEN 'person_to_user' THEN amount_cents ELSE -amount_cents END END AS delta_cents
            FROM movements WHERE archived_at IS NULL
            UNION ALL SELECT dest_account_id,date,id,amount_cents FROM movements WHERE type='transfer' AND archived_at IS NULL
            UNION ALL SELECT shared_account_id,date,id,amount_cents FROM account_contributions WHERE archived_at IS NULL
            UNION ALL SELECT source_account_id,date,id,-amount_cents FROM account_contributions WHERE source_account_id IS NOT NULL AND archived_at IS NULL
        """.trimIndent(), 0)
        driver.execute(null, "DROP VIEW v_actual_income", 0)
        driver.execute(null, """
            CREATE VIEW v_actual_income AS
            SELECT id AS source_id, date, category_id, trip_id, amount_cents
            FROM movements WHERE type = 'income' AND archived_at IS NULL
        """.trimIndent(), 0)
        driver.execute(null, "DROP VIEW v_person_balance", 0)
        driver.execute(null, """
            CREATE VIEW v_person_balance AS
            SELECT p.id AS person_id,
              COALESCE((SELECT SUM(sl.owed_amount_cents) FROM split_lines sl
                JOIN splits s ON s.id = sl.split_id JOIN movements m ON m.id = s.movement_id
                WHERE sl.person_id = p.id AND sl.participant_kind = 'person' AND s.payer_person_id IS NULL
                  AND COALESCE(m.expense_funding, 'owner') = 'owner'
                  AND m.archived_at IS NULL AND s.archived_at IS NULL AND sl.archived_at IS NULL), 0)
              - COALESCE((SELECT SUM(sl.owed_amount_cents) FROM split_lines sl JOIN splits s ON s.id = sl.split_id
                WHERE s.payer_person_id = p.id AND sl.participant_kind = 'user'
                  AND s.archived_at IS NULL AND sl.archived_at IS NULL), 0)
              - COALESCE((SELECT SUM(amount_cents) FROM movements WHERE type = 'settlement' AND person_id = p.id
                AND settlement_direction = 'person_to_user' AND archived_at IS NULL), 0)
              + COALESCE((SELECT SUM(amount_cents) FROM movements WHERE type = 'settlement' AND person_id = p.id
                AND settlement_direction = 'user_to_person' AND archived_at IS NULL), 0) AS balance_cents
            FROM people p
        """.trimIndent(), 0)
        // The current movement summary names the column too; none of the v16 checks read it.
        driver.execute(null, "DROP VIEW v_movement_summary", 0)
        driver.execute(null, "ALTER TABLE account_contributions DROP COLUMN direction", 0)
        driver.execute(null, "UPDATE meta SET value='16' WHERE key='schema_version'", 0)
        val at = "2026-01-01T00:00:00Z"
        listOf(
            "INSERT INTO people(id,name,created_at,updated_at) VALUES ('person','Alba','$at','$at')",
            "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('personal','Personal',10000,'bank','personal','$at','$at'),('shared','Shared',10000,'bank','personal','$at','$at')",
            "INSERT INTO account_members(id,account_id,participant_kind,person_id,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('owner','shared','user',NULL,5000,5000,'$at','$at'),('member','shared','person','person',5000,5000,'$at','$at')",
            "UPDATE accounts SET ownership_kind='shared' WHERE id='shared'",
            "INSERT INTO account_contributions(id,shared_account_id,contributor_kind,person_id,source_account_id,amount_cents,date,created_at,updated_at) VALUES ('contribution','shared','user',NULL,'personal',2000,'2026-01-02','$at','$at')",
            "INSERT INTO movements(id,type,amount_cents,date,account_id,created_at,updated_at) VALUES ('income','income',3000,'2026-01-03','shared','$at','$at')",
            "INSERT INTO splits(id,movement_id,entry_method,created_at,updated_at) VALUES ('income-split','income','exact','$at','$at')",
            "INSERT INTO split_lines(id,split_id,participant_kind,person_id,owed_amount_cents,created_at,updated_at) VALUES ('income-user','income-split','user',NULL,1200,'$at','$at'),('income-person','income-split','person','person',1800,'$at','$at')",
        ).forEach { driver.execute(null, it, 0) }
        // The v16 flaw the migration removes: the other member's share of an income read as debt.
        assertEquals(1_800L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='person'"))

        GestorDatabase.Schema.migrate(driver, 16, 17)

        assertEquals("17", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals("in", driver.selectString("SELECT direction FROM account_contributions WHERE id='contribution'"))
        assertEquals(15_000L, driver.selectLong("SELECT current_balance_cents FROM v_account_balance WHERE account_id='shared'"))
        assertEquals(0L, driver.selectLong("SELECT balance_cents FROM v_person_balance WHERE person_id='person'"))
        assertEquals(1_200L, driver.selectLong("SELECT SUM(amount_cents) FROM v_actual_income"))

        driver.execute(null, "INSERT INTO account_contributions(id,shared_account_id,direction,contributor_kind,person_id,source_account_id,amount_cents,date,created_at,updated_at) VALUES ('withdrawal','shared','out','user',NULL,'personal',500,'2026-01-04','$at','$at')", 0)
        assertEquals(14_500L, driver.selectLong("SELECT current_balance_cents FROM v_account_balance WHERE account_id='shared'"))
        assertEquals(8_500L, driver.selectLong("SELECT current_balance_cents FROM v_account_balance WHERE account_id='personal'"))
        assertFails {
            driver.execute(null, "INSERT INTO account_contributions(id,shared_account_id,direction,contributor_kind,person_id,amount_cents,date,created_at,updated_at) VALUES ('sideways','shared','sideways','person','person',100,'2026-01-04','$at','$at')", 0)
        }
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM pragma_foreign_key_check"))
    }

    @Test
    fun `v15 to v16 migration enforces shared account integrity`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        GestorDatabase.Schema.create(driver)
        // v15 knew shared accounts but not the split a shared-account expense is consumed through.
        driver.execute(null, "ALTER TABLE movements DROP COLUMN shared_split_id", 0)
        driver.execute(null, "UPDATE meta SET value='15' WHERE key='schema_version'", 0)

        GestorDatabase.Schema.migrate(driver, 15, 16)

        assertEquals("16", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertFails {
            driver.execute(
                null,
                "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('invalid','Invalid',0,'bank','shared','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')",
                0,
            )
        }

        driver.execute(null, "INSERT INTO people(id,name,created_at,updated_at) VALUES ('person','Alba','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')", 0)
        driver.execute(null, "INSERT INTO accounts(id,name,starting_balance_cents,type,ownership_kind,created_at,updated_at) VALUES ('shared','Shared',0,'bank','personal','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')", 0)
        driver.execute(null, "INSERT INTO account_members(id,account_id,participant_kind,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('owner','shared','user',5000,5000,'2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')", 0)
        driver.execute(null, "INSERT INTO account_members(id,account_id,participant_kind,person_id,ownership_basis_points,default_expense_basis_points,created_at,updated_at) VALUES ('person-member','shared','person','person',5000,5000,'2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')", 0)
        driver.execute(null, "UPDATE accounts SET ownership_kind='shared' WHERE id='shared'", 0)

        assertFails {
            driver.execute(
                null,
                "INSERT INTO account_contributions(id,shared_account_id,contributor_kind,person_id,source_account_id,amount_cents,date,created_at,updated_at) VALUES ('bad','shared','user',NULL,'shared',100,'2026-01-01','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')",
                0,
            )
        }
        assertFails {
            driver.execute(
                null,
                "INSERT INTO movements(id,type,amount_cents,date,account_id,expense_funding,created_at,updated_at) VALUES ('bad-expense','expense',100,'2026-01-01','shared','owner','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')",
                0,
            )
        }
        // The column the migration adds, and the rule that comes with it.
        assertFails {
            driver.execute(
                null,
                "INSERT INTO movements(id,type,amount_cents,date,account_id,expense_funding,shared_split_id,created_at,updated_at) VALUES ('no-split','expense',100,'2026-01-01','shared','shared_account',NULL,'2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')",
                0,
            )
        }
    }

    @Test
    fun `v14 to v15 migration adds shared accounts without changing existing balances`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        driver.execute(null, "DROP VIEW v_account_allocation", 0)
        driver.execute(null, "DROP VIEW v_goal_progress", 0)
        driver.execute(null, "DROP VIEW v_account_value", 0)
        driver.execute(null, "DROP VIEW v_person_balance", 0)
        driver.execute(null, "DROP VIEW v_movement_summary", 0)
        driver.execute(null, "DROP VIEW v_account_balance", 0)
        driver.execute(null, "DROP VIEW v_account_flow", 0)
        driver.execute(null, """
            CREATE VIEW v_account_flow AS
            SELECT account_id,date,id AS movement_id,
              CASE type WHEN 'income' THEN amount_cents WHEN 'refund' THEN amount_cents
                WHEN 'expense' THEN -amount_cents WHEN 'transfer' THEN -amount_cents
                WHEN 'settlement' THEN CASE settlement_direction WHEN 'person_to_user' THEN amount_cents ELSE -amount_cents END END AS delta_cents
            FROM movements WHERE archived_at IS NULL
            UNION ALL SELECT dest_account_id,date,id,amount_cents FROM movements
            WHERE type='transfer' AND archived_at IS NULL
        """.trimIndent(), 0)
        driver.execute(null, """
            CREATE VIEW v_account_balance AS
            SELECT a.id AS account_id, a.starting_balance_cents + COALESCE((SELECT SUM(f.delta_cents) FROM v_account_flow f WHERE f.account_id=a.id),0) AS current_balance_cents
            FROM accounts a
        """.trimIndent(), 0)
        // A v14 database carries none of the integrity triggers v16 adds, and SQLite re-checks
        // every object that references a table when one of its columns is dropped. The triggers on
        // account_members and account_contributions go with their tables.
        listOf(
            "account_reject_direct_shared_insert",
            "account_validate_members_before_becoming_shared",
            "movements_validate_shared_expense_funding_insert",
            "movements_validate_shared_expense_funding_update",
            "splits_reject_archive_for_active_shared_expense",
        ).forEach { trigger -> driver.execute(null, "DROP TRIGGER IF EXISTS $trigger", 0) }
        driver.execute(null, "DROP TABLE account_contributions", 0)
        driver.execute(null, "DROP TABLE account_members", 0)
        driver.execute(null, "ALTER TABLE accounts DROP COLUMN ownership_kind", 0)
        driver.execute(null, "ALTER TABLE movements DROP COLUMN shared_split_id", 0)
        driver.execute(null, "ALTER TABLE movements DROP COLUMN expense_funding", 0)
        driver.execute(null, "UPDATE meta SET value='14' WHERE key='schema_version'", 0)
        driver.execute(null, "INSERT INTO accounts(id,name,starting_balance_cents,type,created_at,updated_at) VALUES ('existing','Existing',12345,'bank','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')", 0)

        GestorDatabase.Schema.migrate(driver, 14, 15)

        assertEquals("15", driver.selectString("SELECT value FROM meta WHERE key='schema_version'"))
        assertEquals(12_345L, driver.selectLong("SELECT owner_value_cents FROM v_account_value WHERE account_id='existing'"))
        assertEquals("personal", driver.selectString("SELECT ownership_kind FROM accounts WHERE id='existing'"))
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM pragma_foreign_key_check"))
    }

    @Test
    fun `v11 to v12 migration adds savings goals and their views for an upgrading database`() {
        // A fresh install gets the goal views from the generated schema, but an upgrading database
        // never re-runs it: the migration itself must leave the views Goals.sq queries behind.
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        GestorDatabase.Schema.create(driver)
        driver.execute(null, "DROP VIEW v_goal_progress", 0)
        driver.execute(null, "DROP VIEW v_goal_allocation", 0)
        driver.execute(null, "DROP VIEW v_account_allocation", 0)
        driver.execute(null, "DROP TABLE goal_allocations", 0)
        driver.execute(null, "DROP TABLE goals", 0)
        driver.execute(null, "UPDATE meta SET value = '11' WHERE key = 'schema_version'", 0)
        driver.execute(
            null,
            """
            INSERT INTO accounts(id, name, starting_balance_cents, type, created_at, updated_at)
            VALUES ('acc-savings', 'Estalvi', 100000, 'savings', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )

        GestorDatabase.Schema.migrate(driver, 11, 12)

        assertEquals("12", driver.selectString("SELECT value FROM meta WHERE key = 'schema_version'"))
        assertEquals(
            3L,
            driver.selectLong(
                """
                SELECT COUNT(*) FROM sqlite_master
                WHERE type = 'view'
                  AND name IN ('v_goal_allocation', 'v_goal_progress', 'v_account_allocation')
                """.trimIndent(),
            ),
        )

        // The upgraded schema must accept both funding modes and report canonical progress.
        driver.execute(
            null,
            """
            INSERT INTO goals(
                id, name, target_amount_cents, account_id, funding_mode, status, created_at, updated_at
            ) VALUES
                ('g-ded', 'Cotxe', 500000, 'acc-savings', 'dedicated_account', 'active',
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'),
                ('g-alloc', 'Viatge', 80000, 'acc-savings', 'allocations', 'active',
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO goal_allocations(
                id, goal_id, account_id, date, amount_cents, created_at, updated_at
            ) VALUES ('al-1', 'g-alloc', 'acc-savings', '2026-02-01', 30000,
                      '2026-02-01T00:00:00Z', '2026-02-01T00:00:00Z')
            """.trimIndent(),
            0,
        )

        assertEquals(
            100_000L,
            driver.selectLong("SELECT saved_cents FROM v_goal_progress WHERE goal_id = 'g-ded'"),
        )
        assertEquals(
            30_000L,
            driver.selectLong("SELECT saved_cents FROM v_goal_progress WHERE goal_id = 'g-alloc'"),
        )
        assertEquals(
            70_000L,
            driver.selectLong("SELECT unallocated_cents FROM v_account_allocation WHERE account_id = 'acc-savings'"),
        )
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM pragma_foreign_key_check"))
    }

    @Test
    fun `v10 to v11 migration rebuilds templates without losing rows or movement links`() {
        // The rebuild drops and recreates `templates` while `movements.template_id` points at it,
        // so this guards the real hazard: a lost template, a severed recurring movement, or a
        // foreign-key violation under the enforcement the app actually runs with.
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        driver.execute(null, "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '10')", 0)
        // Foreign-key enforcement is on, so the rebuilt table's parents must exist to insert into.
        listOf("accounts", "categories", "tags", "trips", "people").forEach { table ->
            driver.execute(null, "CREATE TABLE $table (id TEXT PRIMARY KEY)", 0)
        }
        driver.execute(null, "INSERT INTO accounts VALUES ('acc')", 0)
        driver.execute(
            null,
            """
            CREATE TABLE templates (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL CHECK (type IN ('expense','income','transfer')),
                amount_cents INTEGER, account_id TEXT NOT NULL REFERENCES accounts(id),
                dest_account_id TEXT REFERENCES accounts(id),
                category_id TEXT REFERENCES categories(id), tag_id TEXT REFERENCES tags(id),
                trip_id TEXT REFERENCES trips(id), name TEXT, payee TEXT, notes TEXT,
                split_config TEXT, frequency TEXT NOT NULL, interval_count INTEGER,
                custom_unit TEXT, day_of_month INTEGER, weekday INTEGER,
                next_due_date TEXT NOT NULL, amount_is_variable INTEGER NOT NULL DEFAULT 0,
                amount_flex_cents INTEGER, date_flex_days INTEGER, lead_notification_days INTEGER,
                status TEXT NOT NULL DEFAULT 'active', created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL, archived_at TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE movements (
                id TEXT PRIMARY KEY, type TEXT NOT NULL, amount_cents INTEGER NOT NULL,
                date TEXT NOT NULL, account_id TEXT NOT NULL, person_id TEXT,
                settlement_direction TEXT, template_id TEXT REFERENCES templates(id),
                created_at TEXT NOT NULL, updated_at TEXT NOT NULL, archived_at TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO templates
                (id, type, amount_cents, account_id, frequency, next_due_date, notes,
                 created_at, updated_at)
            VALUES
                ('lloguer', 'expense', 75000, 'acc', 'monthly', '2026-10-01', 'pis',
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO movements
                (id, type, amount_cents, date, account_id, person_id, settlement_direction,
                 template_id, created_at, updated_at)
            VALUES
                ('mv-recurring', 'expense', 75000, '2026-09-01', 'acc', NULL, NULL, 'lloguer',
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'),
                ('mv-settlement', 'settlement', 2000, '2026-09-02', 'acc', 'p1', 'person_to_user',
                 NULL, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )
        driver.execute(null, "PRAGMA user_version = 10", 0)

        GestorDatabase.Schema.migrate(driver, 10, 11)

        assertEquals("pis", driver.selectString("SELECT notes FROM templates WHERE id = 'lloguer'"))
        assertEquals(
            "lloguer",
            driver.selectString("SELECT template_id FROM movements WHERE id = 'mv-recurring'"),
        )
        // Existing settlements consumed debt without restriction, so they backfill to 'all'.
        assertEquals(
            "all",
            driver.selectString("SELECT settlement_scope FROM movements WHERE id = 'mv-settlement'"),
        )
        assertNull(driver.selectString("SELECT settlement_scope FROM movements WHERE id = 'mv-recurring'"))
        assertEquals(0L, driver.selectLong("SELECT COUNT(*) FROM pragma_foreign_key_check"))
        assertEquals(
            0L,
            driver.selectLong(
                "SELECT COUNT(*) FROM sqlite_master WHERE name IN ('templates_new', 'templates_migration_backup')",
            ),
        )
        assertEquals(
            1L,
            driver.selectLong(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_templates_next_due'",
            ),
        )
        assertEquals("11", driver.selectString("SELECT value FROM meta WHERE key = 'schema_version'"))
    }

    @Test
    fun `v9 to v10 migration removes dormant auto-categorization rules`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        GestorDatabase.Schema.create(driver)
        driver.execute(
            null,
            """
            CREATE TABLE auto_cat_rules (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                priority INTEGER NOT NULL,
                conditions TEXT NOT NULL,
                active INTEGER NOT NULL,
                created_at TEXT NOT NULL
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO auto_cat_rules VALUES ('rule', 'Rule', 1, '{}', 1, '2026-01-01T00:00:00Z')",
            0,
        )
        driver.execute(null, "UPDATE meta SET value = '9' WHERE key = 'schema_version'", 0)
        driver.execute(null, "PRAGMA user_version = 9", 0)

        GestorDatabase.Schema.migrate(driver, 9, 10)

        val tableCount = driver.executeQuery(
            null,
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'auto_cat_rules'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getLong(0)!!) },
            0,
        ).value
        val schemaVersion = driver.executeQuery(
            null,
            "SELECT value FROM meta WHERE key = 'schema_version'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)!!) },
            0,
        ).value
        assertEquals(0L, tableCount)
        assertEquals("10", schemaVersion)
    }

    @Test
    fun `v8 to v9 migration applies derived refund attribution view`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        GestorDatabase.Schema.create(driver)
        driver.execute(null, "UPDATE meta SET value = '8' WHERE key = 'schema_version'", 0)
        driver.execute(null, "PRAGMA user_version = 8", 0)

        GestorDatabase.Schema.migrate(driver, 8, 9)

        val schemaVersion = driver.executeQuery(
            null,
            "SELECT value FROM meta WHERE key = 'schema_version'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)!!) },
            0,
        ).value
        assertEquals("9", schemaVersion)
    }

    @Test
    fun `v7 to v8 migration adds budget inclusion rules with safe defaults`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)
        driver.execute(null, "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '7')", 0)
        driver.execute(
            null,
            """
            CREATE TABLE budgets (
                id TEXT PRIMARY KEY, scope TEXT NOT NULL, category_id TEXT, trip_id TEXT,
                period TEXT NOT NULL, limit_amount_cents INTEGER NOT NULL,
                alert_threshold_percent INTEGER, created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
                archived_at TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO budgets VALUES
                ('food-monthly', 'category', 'food', NULL, 'monthly', 30000, NULL,
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', NULL)
            """.trimIndent(),
            0,
        )
        driver.execute(null, "PRAGMA user_version = 7", 0)

        GestorDatabase.Schema.migrate(driver, 7, 8)

        val inclusion = driver.executeQuery(
            null,
            "SELECT include_trip_expenses, include_extraordinary_expenses FROM budgets WHERE id = 'food-monthly'",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0)!! to cursor.getLong(1)!!)
            },
            0,
        ).value
        assertEquals(1L to 1L, inclusion)
        val schemaVersion = driver.executeQuery(
            null,
            "SELECT value FROM meta WHERE key = 'schema_version'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)!!) },
            0,
        ).value
        assertEquals("8", schemaVersion)
    }

    @Test
    fun `v6 to v7 migration preserves rules and removes their legacy start date`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)
        driver.execute(null, "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '6')", 0)
        driver.execute(
            null,
            """
            CREATE TABLE budgets (
                id TEXT PRIMARY KEY, scope TEXT NOT NULL, category_id TEXT, trip_id TEXT,
                period TEXT NOT NULL, limit_amount_cents INTEGER NOT NULL, start_date TEXT,
                alert_threshold_percent INTEGER, created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
                archived_at TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO budgets VALUES
                ('food-monthly', 'category', 'food', NULL, 'monthly', 30000, '2026-08-10', NULL,
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', NULL)
            """.trimIndent(),
            0,
        )
        driver.execute(null, "PRAGMA user_version = 6", 0)

        GestorDatabase.Schema.migrate(driver, 6, 7)

        val columns = mutableListOf<String>()
        driver.executeQuery(
            null,
            "PRAGMA table_info(budgets)",
            { cursor ->
                while (cursor.next().value) columns += cursor.getString(1)!!
                QueryResult.Value(Unit)
            },
            0,
        )
        assertTrue("budgets.start_date must be removed", "start_date" !in columns)
        val limit = driver.executeQuery(
            null,
            "SELECT limit_amount_cents FROM budgets WHERE id = 'food-monthly'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getLong(0)!!) },
            0,
        ).value
        assertEquals(30_000L, limit)
    }

    @Test
    fun `v5 to v6 migration preserves budgets and permits yearly category limits`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)
        driver.execute(null, "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '5')", 0)
        driver.execute(
            null,
            """
            CREATE TABLE budgets (
                id TEXT PRIMARY KEY,
                scope TEXT NOT NULL,
                category_id TEXT,
                trip_id TEXT,
                period TEXT NOT NULL,
                limit_amount_cents INTEGER NOT NULL,
                start_date TEXT,
                alert_threshold_percent INTEGER,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                archived_at TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO budgets VALUES
                ('food-monthly', 'category', 'food', NULL, 'monthly', 30000, NULL, NULL,
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', NULL)
            """.trimIndent(),
            0,
        )
        driver.execute(null, "PRAGMA user_version = 5", 0)

        GestorDatabase.Schema.migrate(driver, 5, 6)

        val preservedPeriod = driver.executeQuery(
            null,
            "SELECT period FROM budgets WHERE id = 'food-monthly'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)!!) },
            0,
        ).value
        assertEquals("monthly", preservedPeriod)
        driver.execute(
            null,
            """
            INSERT INTO budgets VALUES
                ('food-yearly', 'category', 'food', NULL, 'yearly', 300000, NULL, NULL,
                 '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', NULL)
            """.trimIndent(),
            0,
        )
        val schemaVersion = driver.executeQuery(
            null,
            "SELECT value FROM meta WHERE key = 'schema_version'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)!!) },
            0,
        ).value
        assertEquals("6", schemaVersion)
    }

    @Test
    fun `v1 to v2 migration adds tag_id to splits and updates schema_version`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)

        // Build minimal v1 schema. FK enforcement is off so we don't need every
        // referenced table — this test is about schema shape, not data integrity.
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)

        driver.execute(
            null,
            "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            0,
        )
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '1')", 0)

        // v1 splits table: no tag_id column, no tag_id CHECK.
        driver.execute(
            null,
            """
            CREATE TABLE splits (
                id                 TEXT    PRIMARY KEY,
                movement_id        TEXT,
                payer_person_id    TEXT,
                entry_method       TEXT    NOT NULL,
                total_amount_cents INTEGER,
                date               TEXT,
                description        TEXT,
                category_id        TEXT,
                trip_id            TEXT,
                created_at         TEXT    NOT NULL,
                updated_at         TEXT    NOT NULL,
                archived_at        TEXT
            )
            """.trimIndent(),
            0,
        )

        // Insert a type-4 (external-payer) split row using the v1 schema.
        driver.execute(
            null,
            """
            INSERT INTO splits (id, movement_id, payer_person_id, entry_method,
                total_amount_cents, date, description, created_at, updated_at)
            VALUES ('split-1', NULL, 'person-1', 'exact', 1000, '2026-01-01',
                'Sopar', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )

        driver.execute(null, "PRAGMA user_version = 1", 0)

        // Apply the v1 → v2 migration (runs 1.sqm: ALTER TABLE + UPDATE meta).
        GestorDatabase.Schema.migrate(driver, 1, 2)

        // Assert tag_id now appears in the splits table.
        val columns = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA table_info(splits)",
            mapper = { cursor ->
                while (cursor.next().value) {
                    columns.add(cursor.getString(1)!!) // column index 1 = name
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        assertTrue("splits.tag_id must exist after migration", "tag_id" in columns)

        // Assert the pre-existing row has tag_id = NULL (new column default).
        val tagId = driver.executeQuery(
            identifier = null,
            sql = "SELECT tag_id FROM splits WHERE id = 'split-1'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0))
            },
            parameters = 0,
        ).value
        assertNull("pre-existing split row must have tag_id = NULL after migration", tagId)

        // Assert meta.schema_version was bumped to '2'.
        val schemaVersion = driver.executeQuery(
            identifier = null,
            sql = "SELECT value FROM meta WHERE key = 'schema_version'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("schema_version must be '2' after migration", "2", schemaVersion)

        // Assert v_movement_summary view was created by the migration.
        val viewCount = driver.executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM sqlite_master WHERE type='view' AND name='v_movement_summary'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("v_movement_summary view must exist after migration", 1L, viewCount)

        // Regression: the view text embedded in this migration (1.sqm, generated from
        // shared/migrations/002_add_splits_tag_id.sql) must be kept in sync with
        // shared/queries/v_movement_summary.sql. A v1 database only ever gets this migration's
        // hardcoded copy — it never sees a later edit to the "fresh install" view unless this
        // migration's copy is updated too, causing "no such column" at query time for anyone
        // upgrading from v1. Assert on a column added after the migration file was first written.
        val viewSql = driver.executeQuery(
            identifier = null,
            sql = "SELECT sql FROM sqlite_master WHERE type='view' AND name='v_movement_summary'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0)!!)
            },
            parameters = 0,
        ).value
        assertTrue(
            "v_movement_summary as recreated by the v1->v2 migration is missing refunds_expense_id " +
                "(shared/migrations/002_add_splits_tag_id.sql's embedded view copy is stale " +
                "relative to shared/queries/v_movement_summary.sql)",
            "refunds_expense_id" in viewSql,
        )
    }

    @Test
    fun `v2 to v3 migration adds category_id and trip_type to tags and updates schema_version`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)

        // Build minimal v2 schema. FK enforcement is off so we don't need every
        // referenced table — this test is about schema shape, not data integrity.
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)

        driver.execute(
            null,
            "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            0,
        )
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '2')", 0)

        // v2 tags table: no category_id/trip_type columns, no scope CHECK.
        driver.execute(
            null,
            """
            CREATE TABLE tags (
                id          TEXT PRIMARY KEY,
                name        TEXT NOT NULL,
                icon        TEXT,
                color       TEXT,
                trip_id     TEXT,
                created_at  TEXT NOT NULL,
                updated_at  TEXT NOT NULL,
                archived_at TEXT
            )
            """.trimIndent(),
            0,
        )

        // Insert a pre-existing global tag using the v2 schema.
        driver.execute(
            null,
            """
            INSERT INTO tags (id, name, trip_id, created_at, updated_at)
            VALUES ('tag-1', 'Menjar', NULL, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )

        driver.execute(null, "PRAGMA user_version = 2", 0)

        // Apply the v2 → v3 migration (runs 2.sqm: two ALTER TABLE + UPDATE meta).
        GestorDatabase.Schema.migrate(driver, 2, 3)

        // Assert category_id and trip_type now appear in the tags table.
        val columns = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA table_info(tags)",
            mapper = { cursor ->
                while (cursor.next().value) {
                    columns.add(cursor.getString(1)!!) // column index 1 = name
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        assertTrue("tags.category_id must exist after migration", "category_id" in columns)
        assertTrue("tags.trip_type must exist after migration", "trip_type" in columns)

        // Assert the pre-existing row has both new columns = NULL (new column default).
        val (categoryId, tripType) = driver.executeQuery(
            identifier = null,
            sql = "SELECT category_id, trip_type FROM tags WHERE id = 'tag-1'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0) to cursor.getString(1))
            },
            parameters = 0,
        ).value
        assertNull("pre-existing tag row must have category_id = NULL after migration", categoryId)
        assertNull("pre-existing tag row must have trip_type = NULL after migration", tripType)

        // Assert a newly inserted tag can round-trip both new columns.
        driver.execute(
            null,
            """
            INSERT INTO tags (id, name, trip_id, category_id, trip_type, created_at, updated_at)
            VALUES ('tag-2', 'Celebracio', NULL, 'category-1', 'celebration',
                '2026-01-02T00:00:00Z', '2026-01-02T00:00:00Z')
            """.trimIndent(),
            0,
        )
        val (newCategoryId, newTripType) = driver.executeQuery(
            identifier = null,
            sql = "SELECT category_id, trip_type FROM tags WHERE id = 'tag-2'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0) to cursor.getString(1))
            },
            parameters = 0,
        ).value
        assertEquals("category-1", newCategoryId)
        assertEquals("celebration", newTripType)

        // Assert meta.schema_version was bumped to '3'.
        val schemaVersion = driver.executeQuery(
            identifier = null,
            sql = "SELECT value FROM meta WHERE key = 'schema_version'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("schema_version must be '3' after migration", "3", schemaVersion)
    }

    @Test
    fun `v3 to v4 migration creates v_trip_actual_total view and updates schema_version`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)

        // Build a minimal v3 schema: a v3 database has movements/trips but, prior to this
        // migration, had never had v_trip_actual_total created (it was only wired into
        // sharedViewFiles for fresh installs, not into a migration step — the trip-analysis work regression
        // this test guards against). Also includes splits/split_lines (empty) since the v3->v4
        // migration now recreates v_actual_expense too (a second post-close fix, see
        // MigrationTest's dedicated v_actual_expense case below), and its real definition joins
        // against them — SQLite resolves a view body lazily against the tables that exist at
        // query time, not at CREATE VIEW time, so a minimal fixture must have them for the
        // migrated view to be queryable at all.
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)

        driver.execute(
            null,
            "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            0,
        )
        driver.execute(null, "INSERT INTO meta VALUES ('schema_version', '3')", 0)

        driver.execute(
            null,
            """
            CREATE TABLE movements (
                id                   TEXT    PRIMARY KEY,
                type                 TEXT    NOT NULL,
                amount_cents         INTEGER NOT NULL,
                date                 TEXT    NOT NULL,
                account_id           TEXT    NOT NULL,
                dest_account_id      TEXT,
                category_id          TEXT,
                tag_id               TEXT,
                trip_id              TEXT,
                template_id          TEXT,
                person_id            TEXT,
                settlement_direction TEXT,
                refunds_expense_id   TEXT,
                actual_refund_cents  INTEGER,
                is_one_time          INTEGER NOT NULL DEFAULT 0,
                created_at           TEXT    NOT NULL,
                updated_at           TEXT    NOT NULL,
                archived_at          TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE splits (
                id                 TEXT PRIMARY KEY,
                movement_id        TEXT,
                payer_person_id    TEXT,
                date               TEXT,
                description        TEXT,
                category_id        TEXT,
                trip_id            TEXT,
                tag_id             TEXT,
                created_at         TEXT,
                updated_at         TEXT,
                archived_at        TEXT
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE split_lines (
                id                TEXT PRIMARY KEY,
                split_id          TEXT,
                participant_kind  TEXT,
                owed_amount_cents INTEGER,
                archived_at       TEXT
            )
            """.trimIndent(),
            0,
        )

        // Minimal stand-in for v_actual_expense: this test only needs some view by that name to
        // exist so v_trip_actual_total's SELECT resolves. (A real v3 database's actual
        // v_actual_expense shape — and whether the v3->v4 migration correctly recreates it — is
        // covered by the dedicated test below; don't assume this stand-in reflects it.)
        driver.execute(
            null,
            """
            CREATE VIEW v_actual_expense AS
            SELECT trip_id, amount_cents
            FROM movements
            WHERE type = 'expense' AND archived_at IS NULL
            """.trimIndent(),
            0,
        )

        driver.execute(
            null,
            """
            INSERT INTO movements (id, type, amount_cents, date, account_id, trip_id, created_at, updated_at)
            VALUES ('mv-1', 'expense', 1500, '2026-01-01', 'acc-1', 'trip-1',
                '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
            """.trimIndent(),
            0,
        )

        driver.execute(null, "PRAGMA user_version = 3", 0)

        // Apply the v3 → v4 migration (runs 3.sqm: DROP/CREATE VIEW + UPDATE meta).
        GestorDatabase.Schema.migrate(driver, 3, 4)

        // Assert v_trip_actual_total view now exists (this is exactly what Trips.sq's
        // activeTrips/tripById/tripActiveOn LEFT JOIN against; before this migration existed,
        // an existing v3 database migrating forward would hit "no such table: v_trip_actual_total"
        // at query time even though a fresh install had the view).
        val viewCount = driver.executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM sqlite_master WHERE type='view' AND name='v_trip_actual_total'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("v_trip_actual_total view must exist after migration", 1L, viewCount)

        // Assert the view is actually queryable and returns correct aggregated data.
        val total = driver.executeQuery(
            identifier = null,
            sql = "SELECT total_actual_cents FROM v_trip_actual_total WHERE trip_id = 'trip-1'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("v_trip_actual_total must aggregate actual expense cents per trip", 1500L, total)

        // Assert meta.schema_version was bumped to '4'.
        val schemaVersion = driver.executeQuery(
            identifier = null,
            sql = "SELECT value FROM meta WHERE key = 'schema_version'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0)!!)
            },
            parameters = 0,
        ).value
        assertEquals("schema_version must be '4' after migration", "4", schemaVersion)
    }

    @Test
    fun `v3 to v4 migration recreates v_actual_expense so upgraders that predate the tag_id fix can query tag_id`() {
        // v_actual_expense has existed since before schema_version existed at all and was
        // NEVER embedded in any migration before this fix (unlike v_movement_summary, which
        // migration 002/1.sqm has always created). Any database that was ever fresh-created
        // (Schema.create()) before the tag_id fix landed — at schema v1, v2, or v3 — therefore
        // carries the OLD view shape (no tag_id on any branch) forever, since only the v3->v4
        // migration now recreates it. Build exactly that: a full current (v4) database via
        // Schema.create(), then overwrite v_actual_expense with its verbatim pre-fix definition
        // (as it was from its first commit until this fix) and rewind to schema v3, simulating a
        // device whose last applied migration was v2->v3.
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(driver)
        val database = GestorDatabase(driver)

        driver.execute(null, "DROP VIEW v_actual_expense", 0)
        driver.execute(
            null,
            """
            CREATE VIEW v_actual_expense AS
            SELECT
                m.id AS source_id,
                m.date,
                m.category_id,
                m.trip_id,
                CASE
                    WHEN s.id IS NULL THEN m.amount_cents
                    ELSE COALESCE((
                        SELECT sl.owed_amount_cents
                        FROM split_lines sl
                        WHERE sl.split_id = s.id
                          AND sl.participant_kind = 'user'
                          AND sl.archived_at IS NULL
                    ), 0)
                END AS amount_cents,
                m.is_one_time
            FROM movements m
            LEFT JOIN splits s
                ON s.movement_id = m.id
               AND s.archived_at IS NULL
            WHERE m.type = 'expense'
              AND m.archived_at IS NULL

            UNION ALL

            SELECT
                m.id AS source_id,
                m.date,
                m.category_id,
                m.trip_id,
                -COALESCE(m.actual_refund_cents, m.amount_cents) AS amount_cents,
                COALESCE((
                    SELECT e.is_one_time
                    FROM movements e
                    WHERE e.id = m.refunds_expense_id
                ), 0) AS is_one_time
            FROM movements m
            WHERE m.type = 'refund'
              AND m.archived_at IS NULL

            UNION ALL

            SELECT
                s.id AS source_id,
                s.date,
                s.category_id,
                s.trip_id,
                COALESCE((
                    SELECT sl.owed_amount_cents
                    FROM split_lines sl
                    WHERE sl.split_id = s.id
                      AND sl.participant_kind = 'user'
                      AND sl.archived_at IS NULL
                ), 0) AS amount_cents,
                0 AS is_one_time
            FROM splits s
            WHERE s.payer_person_id IS NOT NULL
              AND s.movement_id IS NULL
              AND s.archived_at IS NULL
            """.trimIndent(),
            0,
        )
        driver.execute(null, "UPDATE meta SET value = '3' WHERE key = 'schema_version'", 0)
        driver.execute(null, "PRAGMA user_version = 3", 0)

        val now = "2026-01-01T00:00:00Z"
        driver.execute(
            null,
            """
            INSERT INTO accounts (id, name, starting_balance_cents, type, is_default, display_order, created_at, updated_at)
            VALUES ('acc-1', 'Checking', 0, 'bank', 1, 0, '$now', '$now')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO trips (id, name, type, status, created_at, updated_at)
            VALUES ('trip-1', 'Mallorca', 'trip', 'active', '$now', '$now')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO tags (id, name, trip_id, created_at, updated_at)
            VALUES ('restaurants', 'Restaurants', 'trip-1', '$now', '$now')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO tags (id, name, trip_id, created_at, updated_at)
            VALUES ('transport', 'Transport', 'trip-1', '$now', '$now')
            """.trimIndent(),
            0,
        )
        // A movement carrying its own tag_id directly (the "own" branch of v_actual_expense).
        driver.execute(
            null,
            """
            INSERT INTO movements (id, type, amount_cents, date, account_id, tag_id, trip_id, created_at, updated_at)
            VALUES ('dinner', 'expense', 1000, '2026-08-01', 'acc-1', 'restaurants', 'trip-1', '$now', '$now')
            """.trimIndent(),
            0,
        )
        // A external-payer external split (friend paid) carrying its own tag_id (the branch F7 fixed:
        // this used to be dropped into "Sense etiqueta" because the old tripActualByTag
        // re-joined movements on source_id, which doesn't resolve for a splits.id).
        driver.execute(
            null,
            """
            INSERT INTO people (id, name, created_at, updated_at)
            VALUES ('anna', 'Anna', '$now', '$now')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO splits (id, movement_id, payer_person_id, entry_method, total_amount_cents,
                date, description, trip_id, tag_id, created_at, updated_at)
            VALUES ('split-taxi', NULL, 'anna', 'exact', 1200, '2026-08-01', 'Taxi aeroport',
                'trip-1', 'transport', '$now', '$now')
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO split_lines (id, split_id, participant_kind, owed_amount_cents, created_at, updated_at)
            VALUES ('sl-user', 'split-taxi', 'user', 1200, '$now', '$now')
            """.trimIndent(),
            0,
        )

        val repository = TripAnalysisRepository(database.tripAnalysisQueries)

        // Reproduce the bug for real: against the pre-fix (no tag_id) view, the same query the
        // app runs on Trip detail's "per tag" breakdown must fail exactly as it did in production.
        try {
            repository.actualByTag("trip-1")
            fail(
                "expected tripActualByTag to throw against the pre-fix v_actual_expense " +
                    "(no tag_id column) — if this doesn't throw, the stand-in view above no " +
                    "longer reproduces the reported crash",
            )
        } catch (e: Exception) {
            assertTrue(
                "expected a 'no such column' failure mentioning tag_id, got: ${e.message}",
                e.message?.contains("tag_id", ignoreCase = true) == true,
            )
        }

        // Apply the v3 -> v4 migration (runs 3.sqm: recreates v_actual_expense with tag_id,
        // recreates v_trip_actual_total, bumps schema_version).
        GestorDatabase.Schema.migrate(driver, 3, 4)

        // The real repository query must now succeed and correctly bucket both branches under
        // their own tag (not "Sense etiqueta").
        val tags = repository.actualByTag("trip-1").associate { it.tagId to it.actualCents }
        assertEquals(mapOf("restaurants" to 1_000L, "transport" to 1_200L), tags)
    }

    // The frozen fixture must load the same whichever line endings the checkout gave it.
    @Test
    fun `the frozen v19 schema loads the same with LF and CRLF line endings`() {
        val lf = v19SchemaText().replace("\r\n", "\n")
        val crlf = lf.replace("\n", "\r\n")
        val statementCount = v19Statements(lf).size
        assertTrue("the fixture splits into its statements", statementCount > 50)
        assertEquals(statementCount, v19Statements(crlf).size)

        fun objectsLoadedFrom(schema: String): List<List<String?>> {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            createV19(driver, schema)
            return driver.selectRows("SELECT type, name FROM sqlite_master ORDER BY type, name", 2)
        }
        assertEquals(objectsLoadedFrom(lf), objectsLoadedFrom(crlf))
    }

    // Migration tests run against the frozen v19 schema and today's migrations; a fresh install
    // runs against the SQLDelight schema plus the triggers DatabaseDriverFactory adds. Both must end
    // with the same tables, columns, indexes, views, and triggers, so neither path is tested
    // against a weaker schema than the other.
    @Test
    fun `a fresh install has the same schema as a database upgraded from v19`() {
        val fresh = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        fresh.execute(null, "PRAGMA foreign_keys = ON", 0)
        RepositoryTestSupport.createFreshInstallSchema(fresh)
        val upgraded = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        upgraded.execute(null, "PRAGMA foreign_keys = ON", 0)
        createV19(upgraded)
        upgraded.execute(null, "BEGIN", 0)
        GestorDatabase.Schema.migrate(upgraded, 19, GestorDatabase.Schema.version)
        upgraded.execute(null, "COMMIT", 0)

        val freshSchema = fresh.schemaShape()
        assertTrue("fresh installs carry the integrity triggers", freshSchema.count { it.startsWith("trigger ") } >= 10)
        assertEquals(upgraded.schemaShape(), freshSchema)
    }

    /**
     * Builds the v19 fresh-install database from a frozen copy of its schema, so migration steps up
     * to v19 run against the tables they were written for rather than today's.
     */
    private fun createV19(driver: JdbcSqliteDriver, schema: String = v19SchemaText()) {
        v19Statements(schema).forEach { driver.execute(null, it, 0) }
    }

    private fun v19SchemaText(): String = requireNotNull(javaClass.getResource("/v19_schema.sql")).readText()

    /** The fixture's statements; its `-- @statement` separators are found whatever the line endings. */
    private fun v19Statements(schema: String): List<String> =
        schema.replace("\r\n", "\n").split("\n-- @statement\n")

    /**
     * What a schema is made of, one line per object: each table's columns, and each index, view, and
     * trigger with its definition, whitespace-normalized so formatting alone never differs.
     */
    private fun JdbcSqliteDriver.schemaShape(): List<String> {
        val objects = selectRows(
            "SELECT type, name, sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY type, name",
            3,
        )
        return objects.map { (type, name, sql) ->
            when (type) {
                "table" -> "table $name " + selectRows(
                    "SELECT name, type, \"notnull\", pk FROM pragma_table_info('$name') ORDER BY cid",
                    4,
                ).joinToString()
                else -> "$type $name ${sql.orEmpty().replace(Regex("\\s+"), " ").trim()}"
            }
        }
    }

    private fun JdbcSqliteDriver.selectRows(sql: String, columns: Int): List<List<String?>> =
        executeQuery(null, sql, { cursor ->
            val rows = mutableListOf<List<String?>>()
            while (cursor.next().value) rows += (0 until columns).map { cursor.getString(it) }
            QueryResult.Value(rows)
        }, 0).value

    private companion object {
        /** Canonical finance figures a representation change must leave identical. */
        val FINANCE_FIGURES = listOf(
            "SELECT account_id, current_balance_cents FROM v_account_balance ORDER BY 1" to 2,
            "SELECT account_id, owner_value_cents FROM v_account_value ORDER BY 1" to 2,
            "SELECT account_id, movement_id, delta_cents FROM v_account_flow ORDER BY 1, 2" to 3,
            "SELECT source_id, date, category_id, trip_id, tag_id, amount_cents, is_one_time FROM v_actual_expense ORDER BY 1" to 7,
            "SELECT source_id, amount_cents FROM v_actual_income ORDER BY 1" to 2,
            "SELECT person_id, balance_cents FROM v_person_balance ORDER BY 1" to 2,
            "SELECT trip_id, total_actual_cents FROM v_trip_actual_total ORDER BY 1" to 2,
        )
    }

    private fun JdbcSqliteDriver.selectString(sql: String): String? =
        executeQuery(null, sql, { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)) }, 0).value

    private fun JdbcSqliteDriver.selectLong(sql: String): Long =
        executeQuery(null, sql, { cursor -> cursor.next(); QueryResult.Value(cursor.getLong(0)!!) }, 0).value

    private fun assertFails(block: () -> Unit) {
        try {
            block()
            fail("expected SQLite constraint failure")
        } catch (_: Exception) {
        }
    }
}
