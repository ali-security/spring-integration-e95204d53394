package org.springframework.integration.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.core.ResolvableType;
import org.springframework.integration.mapping.support.JsonHeaders;
import org.springframework.integration.support.MessageBuilder;
import org.springframework.integration.transformer.MessageTransformationException;
import org.springframework.messaging.Message;

public class JsonToObjectTransformerHeaderTypeTests {

	public static class Person {

		private String name;

		public String getName() {
			return this.name;
		}

		public void setName(String name) {
			this.name = name;
		}

	}

	public static class EvilLoader extends ClassLoader {

	}

	static Message<String> msg(String json, Object typeId) {
		return MessageBuilder.withPayload(json).setHeader(JsonHeaders.TYPE_ID, typeId).build();
	}

	static void assertRejected(JsonToObjectTransformer transformer, Message<?> message, String fragment) {
		assertThatThrownBy(() -> transformer.transform(message))
				.isInstanceOf(MessageTransformationException.class)
				.hasRootCauseInstanceOf(IllegalArgumentException.class)
				.hasStackTraceContaining(fragment);
	}

	// ---- what worked before keeps working (the non-breaking proof)

	@Test
	public void applicationClassFromTypeIdHeaderStillWorksByDefault() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		Message<?> out = (Message<?>) transformer.transform(msg("{\"name\":\"bob\"}", Person.class.getName()));
		assertThat(((Person) out.getPayload()).getName()).isEqualTo("bob");
		assertThat(out.getHeaders()).doesNotContainKey(JsonHeaders.TYPE_ID);
	}

	@Test
	public void applicationContainerAndMapContentTypesStillWork() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		Message<?> list = (Message<?>) transformer.transform(MessageBuilder.withPayload("[{\"name\":\"a\"}]")
				.setHeader(JsonHeaders.TYPE_ID, List.class.getName())
				.setHeader(JsonHeaders.CONTENT_TYPE_ID, Person.class.getName()).build());
		assertThat(((List<?>) list.getPayload()).get(0)).isInstanceOf(Person.class);

		Message<?> map = (Message<?>) transformer.transform(MessageBuilder.withPayload("{\"k\":{\"name\":\"a\"}}")
				.setHeader(JsonHeaders.TYPE_ID, Map.class.getName())
				.setHeader(JsonHeaders.KEY_TYPE_ID, String.class.getName())
				.setHeader(JsonHeaders.CONTENT_TYPE_ID, Person.class.getName()).build());
		assertThat(((Map<?, ?>) map.getPayload()).get("k")).isInstanceOf(Person.class);
	}

	@Test
	public void resolvableTypeHeaderAndExplicitTargetStillWork() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		Message<?> out = (Message<?>) transformer.transform(MessageBuilder.withPayload("{\"name\":\"x\"}")
				.setHeader(JsonHeaders.RESOLVABLE_TYPE, ResolvableType.forClass(Person.class)).build());
		assertThat(out.getPayload()).isInstanceOf(Person.class);

		JsonToObjectTransformer explicit = new JsonToObjectTransformer(Person.class);
		assertThat(((Message<?>) explicit.transform(MessageBuilder.withPayload("{\"name\":\"x\"}").build()))
				.getPayload()).isInstanceOf(Person.class);
	}

	// ---- the fix: a header-chosen gadget type is refused

	@Test
	public void gadgetClassFromTypeIdHeaderIsRejected() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		for (String gadget : Arrays.asList("com.sun.rowset.JdbcRowSetImpl", "java.lang.ProcessBuilder",
				"java.net.URLClassLoader", "org.springframework.context.support.ClassPathXmlApplicationContext",
				"org.springframework.beans.factory.config.PropertyPathFactoryBean", "javax.naming.InitialContext",
				"com.sun.org.apache.xalan.internal.xsltc.trax.TemplatesImpl")) {
			assertRejected(transformer, msg("{}", gadget), "denied");
		}
	}

	@Test
	public void gadgetInsideGenericContentOrArrayIsRejected() {
		JsonToObjectTransformer transformer = new JsonToObjectTransformer();
		assertRejected(transformer, MessageBuilder.withPayload("[]")
				.setHeader(JsonHeaders.TYPE_ID, List.class.getName())
				.setHeader(JsonHeaders.CONTENT_TYPE_ID, "com.sun.rowset.JdbcRowSetImpl").build(), "denied");
		assertRejected(transformer, msg("[]", "[Lcom.sun.rowset.JdbcRowSetImpl;"), "denied");
	}

	@Test
	public void subclassOfDeniedClassIsRejected() {
		assertRejected(new JsonToObjectTransformer(), msg("{}", EvilLoader.class.getName()), "denied");
	}

}
