package com.example.blooddonation;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
@SpringBootTest
class BloodDonationApplicationTests {

	@Test
	void contextLoads() {
	}

}
