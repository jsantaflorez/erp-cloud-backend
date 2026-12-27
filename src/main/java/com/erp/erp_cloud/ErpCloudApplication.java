package com.erp.erp_cloud;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ErpCloudApplication {

	public static void main(String[] args) {
		// FE (regla DIAN ZE02): base64 of the XML signature without line breaks. The JDK reads this property only
		// once, when its XML security classes load, so it must be set before anything else starts.
		System.setProperty("com.sun.org.apache.xml.internal.security.ignoreLineBreaks", "true");
		SpringApplication.run(ErpCloudApplication.class, args);
	}

}
