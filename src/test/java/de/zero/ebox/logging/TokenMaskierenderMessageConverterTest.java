package de.zero.ebox.logging;

import static de.zero.ebox.logging.TokenMaskierenderMessageConverter.maskiere;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenMaskierenderMessageConverterTest {

	@Test
	void urlParameter() {
		assertThat(maskiere("GET \"/js-api/mischungxl/getnodes?token=abc123XYZ&since=5\", parameters={masked}"))
				.isEqualTo("GET \"/js-api/mischungxl/getnodes?token=***&since=5\", parameters={masked}");
		assertThat(maskiere("GET \"/x?a=1&token=abc\"")).isEqualTo("GET \"/x?a=1&token=***\"");
		assertThat(maskiere("parameters={token=[abc], a=[1]}")).isEqualTo("parameters={token=***], a=[1]}");
	}

	@Test
	void sqlMitBindWert() {
		assertThat(maskiere("where \"public\".\"tokenauth_tokens\".\"token\" = 'abc''d' and x = 'y'"))
				.isEqualTo("where \"public\".\"tokenauth_tokens\".\"token\" = '***' and x = 'y'");
	}

	@Test
	void andereMeldungenUnveraendert() {
		assertThat(maskiere("Started EboxApplication")).isEqualTo("Started EboxApplication");
		assertThat(maskiere("tokenauth_tokens geladen")).isEqualTo("tokenauth_tokens geladen");
		assertThat(maskiere(null)).isNull();
	}
}
