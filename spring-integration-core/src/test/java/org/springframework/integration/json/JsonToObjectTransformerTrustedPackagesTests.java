package org.springframework.integration.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.integration.json.JsonToObjectTransformerHeaderTypeTests.assertRejected;
import static org.springframework.integration.json.JsonToObjectTransformerHeaderTypeTests.msg;

import org.junit.jupiter.api.Test;

import org.springframework.messaging.Message;

public class JsonToObjectTransformerTrustedPackagesTests {

	private static final String PERSON = JsonToObjectTransformerHeaderTypeTests.Person.class.getName();

	private static final String OTHER = org.springframework.util.StopWatch.class.getName();

	@Test
	public void deniedPackagesCanBeExtended() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		transformer.setDeniedPackages(JsonToObjectTransformerHeaderTypeTests.class.getPackage().getName());
		assertRejected(transformer, msg("{}", PERSON), "denied");
	}

	@Test
	public void trustedPackagesIsAnOptInAllowListOffByDefault() {
		// default: an application class from any package is accepted
		JsonToObjectTransformer byDefault = new JsonToObjectTransformer();
		assertThat(byDefault.transform(msg("{}", OTHER))).isNotNull();

		JsonToObjectTransformer strict = new JsonToObjectTransformer();
		strict.setTrustedPackages(JsonToObjectTransformerHeaderTypeTests.class.getPackage().getName());
		assertThat(((Message<?>) strict.transform(msg("{\"name\":\"a\"}", PERSON))).getPayload())
				.isInstanceOf(JsonToObjectTransformerHeaderTypeTests.Person.class);
		assertThat(((Message<?>) strict.transform(msg("[]", "java.util.ArrayList"))).getPayload()).isNotNull();
		assertRejected(strict, msg("{}", OTHER), "not in the trusted packages");

		// "*" goes back to the default
		strict.setTrustedPackages("*");
		assertThat(strict.transform(msg("{}", OTHER))).isNotNull();
	}

	@Test
	public void deniedStillWinsInStrictMode() {
		JsonToObjectTransformer strict = new JsonToObjectTransformer();
		strict.setTrustedPackages("com.sun");
		assertRejected(strict, msg("{}", "com.sun.rowset.JdbcRowSetImpl"), "denied");
	}

}
