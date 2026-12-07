/*
 * Copyright 2002-2020 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.integration.json;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.core.ResolvableType;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.integration.expression.ExpressionUtils;
import org.springframework.integration.expression.FunctionExpression;
import org.springframework.integration.mapping.support.JsonHeaders;
import org.springframework.integration.support.json.JsonObjectMapper;
import org.springframework.integration.support.json.JsonObjectMapperProvider;
import org.springframework.integration.transformer.AbstractTransformer;
import org.springframework.lang.Nullable;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.util.Assert;

/**
 * Transformer implementation that converts a JSON string payload into an instance of the
 * provided target Class. By default this transformer uses
 * {@linkplain org.springframework.integration.support.json.JsonObjectMapperProvider}
 * factory to get an instance of Jackson JSON-processor
 * if jackson-databind lib is present on the classpath. Any other {@linkplain JsonObjectMapper}
 * implementation can be provided.
 * <p> Since version 3.0, you can omit the target class and the target type can be
 * determined by the {@link JsonHeaders} type entries - including the contents of a
 * one-level container or map type.
 * <p> The type headers can be classes or fully-qualified class names.
 * <p> Since version 5.2.6, a SpEL expression option is provided to let to build a target
 *{@link ResolvableType} somehow externally.
 * <p>A type resolved from the type headers is chosen by whoever produced the message, so
 * it is checked before the JSON is bound to it: a type that is, or extends, a known
 * gadget class or lives in a denied package is rejected with an {@link IllegalArgumentException}
 * (see {@link #setDeniedPackages(String...)}). The check does not apply to a type given
 * explicitly through a constructor or resolved by {@link #setValueTypeExpression(Expression)}.
 * Any other type is accepted, as before. To accept only the types of the packages you trust,
 * use {@link #setTrustedPackages(String...)}.
 *
 * @author Mark Fisher
 * @author Artem Bilan
 *
 * @since 2.0
 *
 * @see JsonObjectMapper
 * @see org.springframework.integration.support.json.JsonObjectMapperProvider
 * @see ResolvableType
 */
public class JsonToObjectTransformer extends AbstractTransformer implements BeanClassLoaderAware {

	private static final List<String> DEFAULT_TRUSTED_PACKAGES =
			Arrays.asList(
					"java.util",
					"java.lang",
					"org.springframework.messaging.support",
					"org.springframework.integration.support",
					"org.springframework.integration.message",
					"org.springframework.integration.store"
			);

	/**
	 * Classes that are denied, with their subclasses, wherever they live.
	 */
	private static final Set<String> DENIED_CLASSES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
			"java.beans.EventHandler",
			"java.lang.ClassLoader",
			"java.lang.Process",
			"java.lang.ProcessBuilder",
			"java.lang.Runtime",
			"java.util.ServiceLoader",
			"java.util.logging.FileHandler"
	)));

	/**
	 * Packages that are denied, with their subpackages: types that open connections,
	 * look up names, load or run code, or can be driven to do so by their setters.
	 */
	private static final List<String> DEFAULT_DENIED_PACKAGES = Collections.unmodifiableList(Arrays.asList(
			// JDK
			"com.sun.deploy",
			"com.sun.jndi",
			"com.sun.org.apache",
			"com.sun.rowset",
			"java.rmi",
			"javax.imageio",
			"javax.management",
			"javax.naming",
			"javax.script",
			"javax.sql.rowset",
			"javax.swing",
			"sun.misc",
			"sun.reflect",
			"sun.rmi",
			"sun.swing",
			// Spring
			"org.springframework.aop",
			"org.springframework.beans.factory",
			"org.springframework.context.support",
			"org.springframework.jdbc.datasource",
			"org.springframework.jndi",
			"org.springframework.transaction.jta",
			// Third party
			"bsh",
			"ch.qos.logback.core.db",
			"com.mchange.v2.c3p0",
			"com.rometools.rome.feed.impl",
			"com.sun.syndication.feed.impl",
			"com.zaxxer.hikari",
			"net.sf.ehcache.transaction",
			"org.apache.activemq",
			"org.apache.commons.beanutils",
			"org.apache.commons.collections.functors",
			"org.apache.commons.collections4.functors",
			"org.apache.commons.dbcp",
			"org.apache.commons.dbcp2",
			"org.apache.ibatis",
			"org.apache.log4j.receivers.db",
			"org.apache.tomcat.dbcp",
			"org.apache.xalan",
			"org.codehaus.groovy",
			"org.mozilla.javascript",
			"org.python.core"
	));

	private final ResolvableType targetType;

	private final JsonObjectMapper<?, ?> jsonObjectMapper;

	private final Set<String> trustedPackages = new LinkedHashSet<>();

	private final Set<String> deniedPackages = new LinkedHashSet<>(DEFAULT_DENIED_PACKAGES);

	private ClassLoader classLoader;

	private Expression valueTypeExpression =
			new FunctionExpression<Message<?>>((message) ->
					obtainResolvableTypeFromHeadersIfAny(message.getHeaders(), this.classLoader));

	private boolean usingDefaultValueTypeExpression = true;

	private EvaluationContext evaluationContext;

	public JsonToObjectTransformer() {
		this((Class<?>) null);
	}

	public JsonToObjectTransformer(@Nullable Class<?> targetClass) {
		this(ResolvableType.forClass(targetClass));
	}

	/**
	 * Construct an instance based on the provided {@link ResolvableType}.
	 * @param targetType the {@link ResolvableType} to use.
	 * @since 5.2
	 */
	public JsonToObjectTransformer(ResolvableType targetType) {
		this(targetType, null);
	}

	public JsonToObjectTransformer(@Nullable JsonObjectMapper<?, ?> jsonObjectMapper) {
		this((Class<?>) null, jsonObjectMapper);
	}

	public JsonToObjectTransformer(@Nullable Class<?> targetClass, @Nullable JsonObjectMapper<?, ?> jsonObjectMapper) {
		this(ResolvableType.forClass(targetClass), jsonObjectMapper);
	}

	/**
	 * Construct an instance based on the provided {@link ResolvableType} and {@link JsonObjectMapper}.
	 * @param targetType the {@link ResolvableType} to use.
	 * @param jsonObjectMapper  the {@link JsonObjectMapper} to use.
	 * @since 5.2
	 */
	public JsonToObjectTransformer(ResolvableType targetType, @Nullable JsonObjectMapper<?, ?> jsonObjectMapper) {
		Assert.notNull(targetType, "'targetType' must not be null");
		this.targetType = targetType;
		this.jsonObjectMapper = (jsonObjectMapper != null) ? jsonObjectMapper : JsonObjectMapperProvider.newInstance();
	}

	@Override
	public void setBeanClassLoader(ClassLoader classLoader) {
		this.classLoader = classLoader;
		if (this.jsonObjectMapper instanceof BeanClassLoaderAware) {
			((BeanClassLoaderAware) this.jsonObjectMapper).setBeanClassLoader(classLoader);
		}
	}

	/**
	 * Configure a SpEL expression to evaluate a {@link ResolvableType}
	 * to instantiate the payload from the incoming JSON.
	 * By default this transformer consults {@link JsonHeaders} in the request message.
	 * If this expression returns {@code null} or {@link ResolvableType} building throws a
	 * {@link ClassNotFoundException}, this transformer falls back to the provided {@link #targetType}.
	 * This logic is present as an expression because {@link JsonHeaders} may not have real class values,
	 * but rather some type ids which have to be mapped to target classes according some external registry.
	 * @param valueTypeExpressionString the SpEL expression to use.
	 * @since 5.2.6
	 */
	public void setValueTypeExpressionString(String valueTypeExpressionString) {
		setValueTypeExpression(EXPRESSION_PARSER.parseExpression(valueTypeExpressionString));
	}

	/**
	 * Configure a SpEL {@link Expression} to evaluate a {@link ResolvableType}
	 * to instantiate the payload from the incoming JSON.
	 * By default this transformer consults {@link JsonHeaders} in the request message.
	 * If this expression returns {@code null} or {@link ResolvableType} building throws a
	 * {@link ClassNotFoundException}, this transformer falls back to the provided {@link #targetType}.
	 * This logic is present as an expression because {@link JsonHeaders} may not have real class values,
	 * but rather some type ids which have to be mapped to target classes according some external registry.
	 * @param valueTypeExpression the SpEL {@link Expression} to use.
	 * @since 5.2.6
	 */
	public void setValueTypeExpression(Expression valueTypeExpression) {
		this.valueTypeExpression = valueTypeExpression;
		this.usingDefaultValueTypeExpression = false;
	}

	/**
	 * Accept, for a type resolved from the {@link JsonHeaders} type headers, only the types
	 * of the given packages (and their subpackages), besides the {@code java.lang},
	 * {@code java.util} and Spring messaging and integration packages. By default, any type
	 * that is not denied (see {@link #setDeniedPackages(String...)}) is accepted. Call this
	 * method when the headers may come from a source you do not trust. The packages are
	 * added to the ones set before; {@code "*"} goes back to the default of accepting any
	 * type that is not denied. A type given explicitly through a constructor or resolved by
	 * {@link #setValueTypeExpression(Expression)} is not checked.
	 * @param trustedPackages the packages to trust.
	 */
	public void setTrustedPackages(String... trustedPackages) {
		for (String trustedPackage : trustedPackages) {
			if ("*".equals(trustedPackage)) {
				this.trustedPackages.clear();
				return;
			}
			this.trustedPackages.add(trustedPackage);
		}
		if (trustedPackages.length > 0) {
			this.trustedPackages.addAll(DEFAULT_TRUSTED_PACKAGES);
		}
	}

	/**
	 * Add packages (and their subpackages) whose types are rejected when resolved from the
	 * {@link JsonHeaders} type headers, to the built-in ones. A class that extends a type
	 * of a denied package is rejected too.
	 * @param deniedPackages the packages to deny.
	 */
	public void setDeniedPackages(String... deniedPackages) {
		this.deniedPackages.addAll(Arrays.asList(deniedPackages));
	}

	@Override
	public String getComponentType() {
		return "json-to-object-transformer";
	}

	@Override
	protected void onInit() {
		super.onInit();
		this.evaluationContext = ExpressionUtils.createStandardEvaluationContext(getBeanFactory());
	}

	@Override
	protected Object doTransform(Message<?> message) {
		ResolvableType valueType = obtainResolvableType(message);

		boolean removeHeaders = false;
		if (valueType != null) {
			if (this.usingDefaultValueTypeExpression) {
				// The target type was chosen by the producer of the message, not by this application.
				assertTypeAllowed(valueType);
			}
			removeHeaders = true;
		}
		else {
			valueType = this.targetType;
		}

		Object result;
		try {
			result = this.jsonObjectMapper.fromJson(message.getPayload(), valueType);

		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		if (removeHeaders) {
			return getMessageBuilderFactory()
					.withPayload(result)
					.copyHeaders(message.getHeaders())
					.removeHeaders(JsonHeaders.HEADERS.toArray(new String[0]))
					.build();
		}
		else {
			return result;
		}
	}

	private void assertTypeAllowed(ResolvableType valueType) {
		Class<?> rawClass = valueType.getRawClass();
		if (rawClass != null) {
			if (isDenied(rawClass)) {
				throw new IllegalArgumentException("The class '" + rawClass.getName() + "' is denied as the target " +
						"type of the JSON conversion: it, or a class it extends, is on the deny list " +
						"(see 'setDeniedPackages()').");
			}
			if (!this.trustedPackages.isEmpty() && !isTrusted(rawClass)) {
				throw new IllegalArgumentException("The class '" + rawClass.getName() + "' is not in the trusted " +
						"packages: " + this.trustedPackages + ". If it is safe to deserialize, add its package " +
						"via 'setTrustedPackages()'.");
			}
		}
		for (ResolvableType generic : valueType.getGenerics()) {
			// A type variable is declared by the class itself, not given by the headers, and
			// a self-referencing bound such as 'E extends Enum<E>' would recurse endlessly.
			if (!(generic.getType() instanceof TypeVariable)) {
				assertTypeAllowed(generic);
			}
		}
	}

	private boolean isDenied(Class<?> type) {
		for (Class<?> cls = elementType(type); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
			String name = cls.getName();
			if (DENIED_CLASSES.contains(name) || isInPackages(name, this.deniedPackages)) {
				return true;
			}
		}
		return false;
	}

	private boolean isTrusted(Class<?> type) {
		return isInPackages(elementType(type).getName(), this.trustedPackages);
	}

	private static Class<?> elementType(Class<?> type) {
		Class<?> elementType = type;
		while (elementType.isArray()) {
			elementType = elementType.getComponentType();
		}
		return elementType;
	}

	private static boolean isInPackages(String className, Set<String> packages) {
		for (String packageName : packages) {
			if (className.startsWith(packageName + ".")) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	private ResolvableType obtainResolvableType(Message<?> message) {
		try {
			return this.valueTypeExpression.getValue(this.evaluationContext, message, ResolvableType.class);
		}
		catch (Exception ex) {
			if (ex.getCause() instanceof ClassNotFoundException) {
				logger.debug("Cannot build a ResolvableType from the request message '" + message +
						"' evaluating expression '" + this.valueTypeExpression.getExpressionString() + "'", ex);
				return null;
			}
			else {
				throw ex;
			}
		}
	}

	@Nullable
	private static ResolvableType obtainResolvableTypeFromHeadersIfAny(MessageHeaders headers,
			ClassLoader classLoader) {

		Object valueType = headers.get(JsonHeaders.RESOLVABLE_TYPE);
		Object typeIdHeader = headers.get(JsonHeaders.TYPE_ID);
		if (!(valueType instanceof ResolvableType) && typeIdHeader != null) {
			valueType =
					JsonHeaders.buildResolvableType(classLoader, typeIdHeader,
							headers.get(JsonHeaders.CONTENT_TYPE_ID), headers.get(JsonHeaders.KEY_TYPE_ID));
		}
		return valueType instanceof ResolvableType
				? (ResolvableType) valueType
				: null;
	}

}
