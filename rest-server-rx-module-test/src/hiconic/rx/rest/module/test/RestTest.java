// ============================================================================
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
// ============================================================================
package hiconic.rx.rest.module.test;

import static com.braintribe.testing.junit.assertions.gm.assertj.core.api.GmAssertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.Test;

import com.braintribe.model.processing.session.api.persistence.PersistenceGmSession;

import hiconic.rx.access.module.api.AccessContract;
import hiconic.rx.hibernate.model.test.Person;
import hiconic.rx.test.common.AbstractRxTest;
import hiconic.rx.web.server.api.WebServerContract;

public class RestTest extends AbstractRxTest {
	private final HttpClient httpClient = HttpClient.newHttpClient();
	
	private int getPort() {
		WebServerContract webServer = platform.getWireContext().contract(WebServerContract.class);
		return webServer.getEffectiveServerPort();
	}
	
	@Test
	public void testGet() throws Exception {
		generateData();
		
		URI uri = URI.create("http://localhost:" + getPort() + "/rest/v2/entities/main-access/Person");
		HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
		HttpResponse<String> response = httpClient.send(request, BodyHandlers.ofString());
		
		String body = response.body();
		
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(body) //
				.contains(Person.T.getTypeSignature()) //
				.contains("Hans") //
		;

		// System.out.println(body);
	}

	@Test
	public void malformedPathsReturnModeledClientErrors() throws Exception {
		assertReason("/rest/v2/entities", 400, "com.braintribe.gm.model.reason.essential.InvalidArgument");
		assertReason("/rest/v2/entities/missing-access/Person", 404, "com.braintribe.gm.model.reason.essential.NotFound");
		assertReason("/rest/v2/entities/main-access/Missing", 404, "com.braintribe.gm.model.reason.essential.NotFound");
		assertReason("/rest/v2/entities/main-access/Person/1/partition/extra", 400,
				"com.braintribe.gm.model.reason.essential.InvalidArgument");
		assertReason("/rest/v2/properties/main-access/Person", 400,
				"com.braintribe.gm.model.reason.essential.InvalidArgument");
	}

	@Test
	public void apiRootIsAvailableWithoutARepresentation() throws Exception {
		HttpResponse<String> getResponse = httpClient.send(request("/rest/v2").GET().build(), BodyHandlers.ofString());
		assertThat(getResponse.statusCode()).isEqualTo(204);
		assertThat(getResponse.body()).isEmpty();

		HttpResponse<String> headResponse = httpClient.send(request("/rest/v2").method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
				BodyHandlers.ofString());
		assertThat(headResponse.statusCode()).isEqualTo(204);
		assertThat(headResponse.body()).isEmpty();
	}

	@Test
	public void unsupportedRootMethodReturnsModeled405WithAllowHeader() throws Exception {
		HttpResponse<String> response = httpClient.send(request("/rest/v2").POST(HttpRequest.BodyPublishers.noBody()).build(),
				BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(405);
		assertThat(response.headers().firstValue("Allow")).hasValue("GET, HEAD");
		assertThat(response.body())
				.contains("com.braintribe.model.service.api.result.Unsatisfied")
				.contains("com.braintribe.gm.model.reason.essential.UnsupportedOperation");
	}

	@Test
	public void unsupportedMethodReturnsModeled405() throws Exception {
		HttpRequest request = request("/rest/v2/entities/main-access/Person")
				.method("PURGE", HttpRequest.BodyPublishers.noBody())
				.build();
		HttpResponse<String> response = httpClient.send(request, BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(405);
		assertThat(response.headers().firstValue("Allow")).isPresent();
		assertThat(response.body())
				.contains("com.braintribe.model.service.api.result.Unsatisfied")
				.contains("com.braintribe.gm.model.reason.essential.UnsupportedOperation");
	}

	private void assertReason(String path, int statusCode, String reasonType) throws Exception {
		HttpResponse<String> response = httpClient.send(request(path).GET().build(), BodyHandlers.ofString());

		assertThat(response.statusCode()).as(path).isEqualTo(statusCode);
		assertThat(response.body()).as(path)
				.contains("com.braintribe.model.service.api.result.Unsatisfied")
				.contains(reasonType);
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + getPort() + path));
	}
	
	private void generateData() {
		PersistenceGmSession session = newSession();
		
		String name = "Hans";
		String lastName = "Wurst";
		
		Person p = session.create(Person.T);
		p.setName(name);
		p.setLastName(lastName);
		session.commit();
	}
	
	
	private PersistenceGmSession newSession() {
		AccessContract contract = platform.getWireContext().contract(AccessContract.class);
		return contract.systemSessionFactory().newSession("main-access");
	}
}
