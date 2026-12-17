/*
 * Copyright © 2026 VenaNocta (venanocta@gmail.com)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jenkinsci.plugins.artifact.deployment.repos;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import java.util.TreeMap;
import java.util.UUID;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.lang.StringUtils;
import org.jenkinsci.plugins.artifact.lifecycle.config.AArtifactRepository;
import org.jenkinsci.plugins.artifact.lifecycle.config.ArtifactRepository;
import org.jenkinsci.plugins.artifact.lifecycle.config.ArtifactRepositoryDescriptor;
import org.jenkinsci.plugins.artifact.lifecycle.config.ArtifactRepositoryTypeProvider;
import org.jenkinsci.plugins.artifact.lifecycle.config.WithDownloadSupport;
import org.jenkinsci.plugins.artifact.lifecycle.config.WithUploadSupport;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.verb.POST;
import com.cloudbees.plugins.credentials.ContextInPath;
import com.cloudbees.plugins.credentials.CredentialsMatchers;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.common.StandardListBoxModel;
import com.cloudbees.plugins.credentials.common.StandardUsernamePasswordCredentials;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.Nullable;
import hudson.Extension;
import hudson.ProxyConfiguration;
import hudson.Util;
import hudson.model.Item;
import hudson.model.ModelObject;
import hudson.security.ACL;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import hudson.util.ListBoxModel.Option;
import jenkins.model.Jenkins;
import net.runeduniverse.lib.utils.common.URIBuilder;
import net.sf.json.JSONObject;

public class SonatypeNexusRepository extends AArtifactRepository implements WithDownloadSupport, WithUploadSupport {

	private static final long serialVersionUID = 1L;

	public static final String DEFAULT_PROTOCOL = "https";
	public static final List<String> PROTOCOLS = List.of("http", "https");

	@CheckForNull
	private URI uri = null;
	@CheckForNull
	private String type = null;
	@CheckForNull
	private String format = null;
	@CheckForNull
	private String repo = null;
	@CheckForNull
	private String credentialId = null;
	private boolean ignoreTlsCert = false;

	public SonatypeNexusRepository(@NonNull final String uuid, final String name, @CheckForNull String description,
			@CheckForNull URI uri, @CheckForNull String type, @CheckForNull String format, @CheckForNull String repo,
			@CheckForNull String credentialId, final boolean ignoreTlsCert) {
		super(UUID.fromString(uuid), name, description);
		this.uri = uri;
		this.type = Util.fixEmptyAndTrim(type);
		this.repo = Util.fixEmptyAndTrim(repo);
		this.format = Util.fixEmptyAndTrim(format);
		this.credentialId = Util.fixEmptyAndTrim(credentialId);
		this.ignoreTlsCert = ignoreTlsCert;
	}

	@DataBoundConstructor
	public SonatypeNexusRepository(@NonNull final String uuid, final String name, @CheckForNull String description) {
		super(UUID.fromString(uuid), name, description);
	}

	public URI getUri() {
		return this.uri;
	}

	public URI getSonatypeNexusApiUri() {
		if (this.uri == null)
			return null;
		return new URIBuilder(this.uri).appendPath("/service/rest/")
				.toURI(null);
	}

	public String getType() {
		return this.type;
	}

	public String getFormat() {
		return this.format;
	}

	public String getRepo() {
		return this.repo;
	}

	// used by jelly
	public String getRepoSelectorRef() {
		return Descriptor.toRepoSelectorRef(this.type, this.format, this.repo);
	}

	public String getCredentialId() {
		return this.credentialId;
	}

	@Override
	public String getDownloadCredentialId() {
		return getCredentialId();
	}

	@Override
	public String getUploadCredentialId() {
		return getCredentialId();
	}

	public boolean getIgnoreTlsCert() {
		return this.ignoreTlsCert;
	}

	@Override
	public boolean hasUploadSupport() {
		return "hosted".equals(type);
	}

	@DataBoundSetter
	public void setUri(@Nullable String uri) {
		final URIBuilder builder;
		try {
			builder = URIBuilder.fromString(uri);
		} catch (URISyntaxException e) {
			this.uri = null;
			return;
		}
		if (builder == null) {
			this.uri = null;
			return;
		}
		builder.fixScheme(DEFAULT_PROTOCOL)
				.applyHostFix();
		this.uri = builder.hasScheme(PROTOCOLS) ? builder.toURI(null) : null;
	}

	@DataBoundSetter
	public void setType(@Nullable final String type) {
		this.type = Util.fixEmptyAndTrim(type);
	}

	@DataBoundSetter
	public void setFormat(@Nullable final String format) {
		this.format = Util.fixEmptyAndTrim(format);
	}

	@DataBoundSetter
	public void setRepo(@Nullable final String repo) {
		this.repo = Util.fixEmptyAndTrim(repo);
	}

	@DataBoundSetter
	public void setCredentialId(@Nullable final String credentialId) {
		this.credentialId = Util.fixEmptyAndTrim(credentialId);
	}

	@DataBoundSetter
	public void setIgnoreTlsCert(final boolean ignoreTlsCert) {
		this.ignoreTlsCert = ignoreTlsCert;
	}

	public static boolean isSupported(final ArtifactRepository repository) {
		return repository instanceof SonatypeNexusRepository;
	}

	@Extension
	public static class Descriptor extends ArtifactRepositoryDescriptor {

		@Override
		public String getDisplayName() {
			return "Sonatype Nexus Repository";
		}

		@Override
		public ArtifactRepository newInstance(final StaplerRequest2 req, final JSONObject formData)
				throws FormException {
			// unwrap repoSelectorRef values
			if (formData.remove("repoSelectorRef") instanceof String ref) {
				final String[] data = fromRepoSelectorRef(ref);
				formData.put("type0", String.join(" ", data));
				formData.put("type", data[0]);
				formData.put("format", data[1]);
				formData.put("repo", data[2]);
			}
			return super.newInstance(req, formData);
		}

		private static final class NoCheckX509TrustManager implements X509TrustManager {
			@Override
			public X509Certificate[] getAcceptedIssuers() {
				return null;
			}

			@Override
			public void checkClientTrusted(X509Certificate[] certs, String authType) {
				// no check
			}

			@Override
			public void checkServerTrusted(X509Certificate[] certs, String authType) {
				// no check
			}
		}

		@Restricted(NoExternalUse.class)
		@POST
		public FormValidation doCheckUri(@AncestorInPath Item item, @ContextInPath ModelObject context,
				@QueryParameter String value, @QueryParameter String credentialsId,
				@QueryParameter final Boolean ignoreTlsCert) {
			value = StringUtils.trimToNull(value);
			if (value == null)
				return FormValidation.error("URI is required");
			final URIBuilder builder;
			try {
				builder = URIBuilder.fromString(value);
			} catch (URISyntaxException e) {
				return FormValidation.error("Invalid URI");
			}

			final List<FormValidation> msgs = new LinkedList<>();
			final String scheme = builder.getScheme();
			if (scheme == null)
				msgs.add(FormValidation.warning("Protocol must be 'https' (default) or 'http'"));
			builder.fixScheme(DEFAULT_PROTOCOL);

			if (!builder.hasScheme(PROTOCOLS))
				return FormValidation.error("Protocol unsupported; allowed Protocols: 'https' (default) or 'http'");

			final URI repoURI = builder.applyHostFix()
					.appendPath("/service/rest/v1/status")
					.toURI(null);
			if (repoURI == null || repoURI.getHost() == null)
				return FormValidation.error("Invalid URL");

			final HttpClient.Builder clientBuilder = ProxyConfiguration.newHttpClientBuilder();
			if (Boolean.TRUE.equals(ignoreTlsCert)) {
				try {
					final SSLContext sslContext = SSLContext.getInstance("TLS");
					sslContext.init(null, new TrustManager[] { new NoCheckX509TrustManager() }, new SecureRandom());
					clientBuilder.sslContext(sslContext);
				} catch (NoSuchAlgorithmException | KeyManagementException e) {
					return FormValidation.warning(e, "Failed to initialize SSLContext");
				}
			}
			final HttpClient client = clientBuilder.followRedirects(HttpClient.Redirect.NORMAL)
					.build();
			final HttpRequest request = ProxyConfiguration.newHttpRequestBuilder(repoURI)
					.GET()
					.build();

			HttpResponse<Void> response;
			try {
				response = client.send(request, BodyHandlers.discarding());
			} catch (IOException | InterruptedException e) {
				response = null;
			}
			switch (response == null ? -1 : response.statusCode()) {
			case 200:
			case 401:
				break;
			case 503:
				msgs.add(FormValidation.error("Server unavailable to service requests!"));
				break;
			default:
				msgs.add(FormValidation.error("Server unreachable!"));
				break;
			}
			return FormValidation.aggregate(msgs);
		}

		public static String toRepoSelectorRef(final String type, final String format, final String repo) {
			return Util.fixNull(type) + ":" + Util.fixNull(format) + ":" + Util.fixNull(repo);
		}

		public static String[] fromRepoSelectorRef(final String ref) {
			String type = null;
			String format = null;
			String repo = null;
			final String[] arr;
			if (ref != null && 3 <= (arr = ref.split(":", 4)).length) {
				type = StringUtils.trimToNull(arr[0]);
				format = StringUtils.trimToNull(arr[1]);
				repo = StringUtils.trimToNull(arr[2]);
			}
			return new String[] { type, format, repo };
		}

		@Restricted(NoExternalUse.class)
		@POST
		public FormValidation doCheckRepoSelectorRef(@ContextInPath ModelObject context, @QueryParameter String value) {
			value = StringUtils.trimToNull(value);
			if (value == null)
				return FormValidation.error("Repository is required");
			return FormValidation.ok();
		}

		public URIBuilder getUriBuilder(final String uri) {
			final URIBuilder b;
			try {
				b = URIBuilder.fromString(uri);
			} catch (URISyntaxException e) {
				return null;
			}
			if (b == null)
				return null;
			b.fixScheme(DEFAULT_PROTOCOL)
					.applyHostFix()
					.appendPath("/service/rest/");
			return b.hasScheme(PROTOCOLS) ? b : null;
		}

		protected static final String TMPL_REPO_OPTION = "[%s] %s: %s";
		protected static final String TMPL_REPO_OPTION_NOT_FOUND = "[%s] %s: %s (unavailable)";

		@Restricted(NoExternalUse.class)
		@POST
		public ListBoxModel doFillRepoSelectorRefItems(@AncestorInPath Item item, @QueryParameter String uri,
				@QueryParameter(value = "repoSelectorRef") String ref, @QueryParameter String credentialId,
				@QueryParameter final Boolean ignoreTlsCert) {
			ref = StringUtils.trimToNull(ref);
			final String[] refData = fromRepoSelectorRef(ref);
			ref = toRepoSelectorRef(refData[0], refData[1], refData[2]);

			final ListBoxModel dropdown = new ListBoxModel();
			dropdown.add("- none -", "");

			final URIBuilder b = getUriBuilder(uri);
			final URI repoURI;
			if (b == null || (repoURI = b.withChildPath("v1/repositories")
					.toURI(null)) == null || repoURI.getHost() == null) {
				if (refData[2] != null) {
					dropdown.add(new Option(
							String.format(TMPL_REPO_OPTION_NOT_FOUND, refData[1], refData[0], refData[2]), ref, true));
				}
				// invalid uri => empty dropdown
				return dropdown;
			}

			final HttpClient.Builder clientBuilder = ProxyConfiguration.newHttpClientBuilder();
			if (Boolean.TRUE.equals(ignoreTlsCert)) {
				try {
					final SSLContext sslContext = SSLContext.getInstance("TLS");
					sslContext.init(null, new TrustManager[] { new NoCheckX509TrustManager() }, new SecureRandom());
					clientBuilder.sslContext(sslContext);
				} catch (NoSuchAlgorithmException | KeyManagementException e) {
					return dropdown;
				}
			}
			final HttpClient client = clientBuilder.followRedirects(HttpClient.Redirect.NORMAL)
					.build();
			final HttpRequest.Builder requestBuilder = ProxyConfiguration.newHttpRequestBuilder(repoURI)
					.GET();
			if ((credentialId = StringUtils.trimToNull(credentialId)) != null) {
				final StandardUsernamePasswordCredentials cred = CredentialsMatchers.firstOrNull( //
						CredentialsProvider.lookupCredentialsInItem( //
								StandardUsernamePasswordCredentials.class, item, null),
						CredentialsMatchers.withId(credentialId));
				if (cred != null) {
					requestBuilder.setHeader("Authorization",
							"Basic " + Base64.encodeBase64String((cred.getUsername() + ":" + cred.getPassword()
									.getPlainText()).getBytes()));
				}
			}
			final HttpRequest request = requestBuilder.build();

			JsonNode rootNode = null;
			try {
				final HttpResponse<String> response = client.send(request, BodyHandlers.ofString());
				if (response.statusCode() == HttpURLConnection.HTTP_OK)
					rootNode = new ObjectMapper().readTree(response.body());
			} catch (IOException | InterruptedException e) {
			}

			boolean found = refData[2] == null;
			if (rootNode != null && rootNode instanceof ArrayNode) {
				final Map<String, String> repoMap = new TreeMap<>();
				final ArrayNode arrayNode = (ArrayNode) rootNode;
				for (Iterator<JsonNode> i = arrayNode.elements(); i.hasNext();) {
					final JsonNode node = i.next();
					final String repoId = getValue(node.get("name"));
					final String format = getValue(node.get("format"));
					final String type = getValue(node.get("type"));
					if (repoId == null || format == null || type == null)
						continue;
					repoMap.put(String.format(TMPL_REPO_OPTION, format, type, repoId),
							toRepoSelectorRef(type, format, repoId));
				}

				for (Entry<String, String> entry : repoMap.entrySet()) {
					final String key = entry.getKey();
					final String repoRef = entry.getValue();
					final boolean f = !found && ref.equals(repoRef);
					dropdown.add(new Option(key, repoRef, f));
					found = found | f;
				}
			}
			if (!found) {
				dropdown.add(new Option( //
						String.format(TMPL_REPO_OPTION_NOT_FOUND, refData[1], refData[0], refData[2]), ref, true));
			}
			return dropdown;
		}

		protected String getValue(final JsonNode node) {
			if (!node.isValueNode())
				return null;
			return node.asText();
		}

		public ListBoxModel doFillCredentialIdItems(@AncestorInPath Item item) {
			if (item == null && !Jenkins.get()
					.hasPermission(Jenkins.ADMINISTER) || item != null && !item.hasPermission(Item.EXTENDED_READ)) {
				return new StandardListBoxModel();
			}
			return new StandardListBoxModel().includeEmptyValue()
					.includeAs(ACL.SYSTEM2, item, StandardUsernamePasswordCredentials.class);
		}

		@Restricted(NoExternalUse.class)
		@POST
		public FormValidation doCheckCredentialId(@AncestorInPath Item item, @QueryParameter String value,
				@QueryParameter String uri, @QueryParameter final Boolean ignoreTlsCert) {
			final URIBuilder b = getUriBuilder(uri);
			if (b == null)
				return FormValidation.ok();

			final URI repoURI = b.appendPath("v1/status")
					.toURI(null);
			// invalid uri => skip check
			if (repoURI == null || repoURI.getHost() == null)
				return FormValidation.ok();

			final HttpClient.Builder clientBuilder = ProxyConfiguration.newHttpClientBuilder();
			if (Boolean.TRUE.equals(ignoreTlsCert)) {
				try {
					final SSLContext sslContext = SSLContext.getInstance("TLS");
					sslContext.init(null, new TrustManager[] { new NoCheckX509TrustManager() }, new SecureRandom());
					clientBuilder.sslContext(sslContext);
				} catch (NoSuchAlgorithmException | KeyManagementException e) {
					return FormValidation.warning(e, "Failed to initialize SSLContext");
				}
			}
			final HttpClient client = clientBuilder.followRedirects(HttpClient.Redirect.NORMAL)
					.build();
			final HttpRequest.Builder requestBuilder = ProxyConfiguration.newHttpRequestBuilder(repoURI)
					.GET();
			if ((value = StringUtils.trimToNull(value)) != null) {
				final StandardUsernamePasswordCredentials cred = CredentialsMatchers.firstOrNull( //
						CredentialsProvider.lookupCredentialsInItem( //
								StandardUsernamePasswordCredentials.class, item, null),
						CredentialsMatchers.withId(value));
				if (cred != null) {
					requestBuilder.setHeader("Authorization",
							"Basic " + Base64.encodeBase64String((cred.getUsername() + ":" + cred.getPassword()
									.getPlainText()).getBytes()));
				}
			}

			final HttpRequest request = requestBuilder.build();
			HttpResponse<Void> response;
			try {
				response = client.send(request, BodyHandlers.discarding());
			} catch (IOException | InterruptedException e) {
				response = null;
			}
			if (response != null && response.statusCode() == 401)
				return FormValidation.warning("Credentials unauthorized!");
			return FormValidation.ok();
		}
	}

	@Extension
	public static class TypeProvider implements ArtifactRepositoryTypeProvider {

		@Override
		public Set<String> getProviderTypes(final ArtifactRepository repository) {
			if (SonatypeNexusRepository.isSupported(repository))
				return Set.of("ST:Nexus-API");
			return Set.of();
		}
	}
}
