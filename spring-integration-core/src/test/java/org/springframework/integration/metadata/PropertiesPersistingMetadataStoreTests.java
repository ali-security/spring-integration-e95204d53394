/*
 * Copyright 2002-2019 the original author or authors.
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

package org.springframework.integration.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;
import java.util.Set;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/**
 * @author Oleg Zhurakousky
 * @author Mark Fisher
 * @author Gunnar Hillert
 * @author Gary Russell
 * @since 2.0
 */
public class PropertiesPersistingMetadataStoreTests {

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	@Test
	public void validateWithDefaultBaseDir() throws Exception {
		File file = new File(System.getProperty("java.io.tmpdir") + "/spring-integration/metadata-store.properties");
		file.delete();
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.afterPropertiesSet();
		assertThat(file.exists()).isTrue();
		assertThat(metadataStore.putIfAbsent("foo", "baz")).isNull();
		assertThat(metadataStore.putIfAbsent("foo", "baz")).isNotNull();
		assertThat(metadataStore.replace("foo", "xxx", "bar")).isFalse();
		assertThat(metadataStore.replace("foo", "baz", "bar")).isTrue();
		metadataStore.close();
		Properties persistentProperties = PropertiesLoaderUtils.loadProperties(new FileSystemResource(file));
		assertThat(persistentProperties).isNotNull();
		assertThat(persistentProperties.size()).isEqualTo(1);
		assertThat(persistentProperties.get("foo")).isEqualTo("bar");
		file.delete();
	}

	@Test
	public void validateWithCustomBaseDir() throws Exception {
		File file = new File(this.folder.getRoot(), "metadata-store.properties");
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(folder.getRoot().getAbsolutePath());
		metadataStore.afterPropertiesSet();
		metadataStore.put("foo", "bar");
		metadataStore.close();
		assertThat(file.exists()).isTrue();
		Properties persistentProperties = PropertiesLoaderUtils.loadProperties(new FileSystemResource(file));
		assertThat(persistentProperties).isNotNull();
		assertThat(persistentProperties.size()).isEqualTo(1);
		assertThat(persistentProperties.get("foo")).isEqualTo("bar");
	}

	@Test
	public void validateWithCustomFileName() throws Exception {
		File file = new File(this.folder.getRoot(), "foo.properties");
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(folder.getRoot().getAbsolutePath());
		metadataStore.setFileName("foo.properties");
		metadataStore.afterPropertiesSet();
		metadataStore.put("foo", "bar");
		metadataStore.close();
		assertThat(file.exists()).isTrue();
		Properties persistentProperties = PropertiesLoaderUtils.loadProperties(new FileSystemResource(file));
		assertThat(persistentProperties).isNotNull();
		assertThat(persistentProperties.size()).isEqualTo(1);
		assertThat(persistentProperties.get("foo")).isEqualTo("bar");
	}

	@Test
	public void metadataStoreFileAndCreatedDirectoryAreOwnerOnly() throws Exception {
		File baseDir = new File(this.folder.getRoot(), "secure-store");
		File file = new File(baseDir, "metadata-store.properties");
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(baseDir.getAbsolutePath());
		metadataStore.afterPropertiesSet();
		metadataStore.put("lastProcessedId", "42");
		metadataStore.close();

		assertThat(file).exists();

		assertThat(file).canRead().canWrite();
		assertThat(baseDir).canRead().canWrite();
		assertThat(baseDir.canExecute()).isTrue();
	}

	@Test
	public void metadataStoreFileAndCreatedDirectoryHaveOwnerOnlyPosixPermissions() throws Exception {
		assumePosix();
		File baseDir = new File(this.folder.getRoot(), "secure-store");
		File file = new File(baseDir, "metadata-store.properties");
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(baseDir.getAbsolutePath());
		metadataStore.afterPropertiesSet();
		metadataStore.put("lastProcessedId", "42");
		metadataStore.close();

		assertThat(Files.getPosixFilePermissions(file.toPath()))
				.containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
		assertThat(Files.getPosixFilePermissions(baseDir.toPath()))
				.containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
						PosixFilePermission.OWNER_EXECUTE);
		Properties persistentProperties = PropertiesLoaderUtils.loadProperties(new FileSystemResource(file));
		assertThat(persistentProperties.get("lastProcessedId")).isEqualTo("42");
	}

	@Test
	public void preExistingDirectoryIsLeftUnchangedAndFileIsOwnerOnly() throws Exception {
		assumePosix();
		File baseDir = this.folder.newFolder("shared-store");
		Set<PosixFilePermission> sharedDirPermissions = PosixFilePermissions.fromString("rwxr-xr-x");
		Files.setPosixFilePermissions(baseDir.toPath(), sharedDirPermissions);
		File file = new File(baseDir, "metadata-store.properties");
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(baseDir.getAbsolutePath());
		metadataStore.afterPropertiesSet();
		metadataStore.put("lastProcessedId", "42");
		metadataStore.close();

		assertThat(Files.getPosixFilePermissions(baseDir.toPath())).isEqualTo(sharedDirPermissions);
		assertThat(Files.getPosixFilePermissions(file.toPath()))
				.containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
	}

	@Test
	public void preExistingWorldReadableFileIsRestrictedToOwner() throws Exception {
		assumePosix();
		File baseDir = this.folder.newFolder("legacy-store");
		File file = new File(baseDir, "metadata-store.properties");
		assertThat(file.createNewFile()).isTrue();
		Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-rw-rw-"));
		PropertiesPersistingMetadataStore metadataStore = new PropertiesPersistingMetadataStore();
		metadataStore.setBaseDirectory(baseDir.getAbsolutePath());
		metadataStore.afterPropertiesSet();

		assertThat(Files.getPosixFilePermissions(file.toPath()))
				.containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
	}

	private static void assumePosix() {
		Assume.assumeTrue("POSIX file permissions are not supported",
				FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
	}

}
