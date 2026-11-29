package cloudwise_backend.aws.controller;

import cloudwise_backend.aws.dto.AwsConnectionSummaryResponse;
import cloudwise_backend.aws.dto.CustomerAwsConnectionInitiationResponse;
import cloudwise_backend.aws.service.CustomerAwsConnectionInitiationService;
import cloudwise_backend.aws.service.CustomerAwsConnectionService;
import cloudwise_backend.common.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.sts.model.StsException;

import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CustomerAwsConnectionControllerTest {

    @Mock
    private CustomerAwsConnectionInitiationService initiationService;

    @Mock
    private CustomerAwsConnectionService connectionService;

    private MockMvc mockMvc;

    private final Authentication auth =
            new UsernamePasswordAuthenticationToken("alice@example.com", "n/a", List.of());

    @BeforeEach
    void setUp() {
        CustomerAwsConnectionController controller =
                new CustomerAwsConnectionController(initiationService, connectionService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void listConnectionsReturnsOnlyAuthenticatedUsersConnectionsWithoutExternalId() throws Exception {
        when(connectionService.listConnections("alice@example.com")).thenReturn(List.of(
                new AwsConnectionSummaryResponse(
                        11L,
                        "748076390893",
                        "arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole",
                        "CONNECTED",
                        LocalDateTime.of(2026, 11, 29, 10, 0)
                ),
                new AwsConnectionSummaryResponse(
                        12L,
                        "123456789012",
                        "arn:aws:iam::123456789012:role/CloudWiseCustomerRole",
                        "PENDING",
                        LocalDateTime.of(2026, 11, 29, 11, 0)
                )
        ));

        mockMvc.perform(get("/api/aws/connections").principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].connectionId").value(11))
                .andExpect(jsonPath("$[0].accountId").value("748076390893"))
                .andExpect(jsonPath("$[0].roleArn").value("arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole"))
                .andExpect(jsonPath("$[0].status").value("CONNECTED"))
                .andExpect(jsonPath("$[1].connectionId").value(12))
                .andExpect(content().string(not(containsString("externalId"))));
    }

    @Test
    void initiateAcceptsCustomReadOnlyRoleArn() throws Exception {
        when(initiationService.initiate(any(), eq("alice@example.com")))
                .thenReturn(new CustomerAwsConnectionInitiationResponse(
                        15L,
                        null,
                        "arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole",
                        "cloudwise-secret-ext-id",
                        "PENDING"
                ));

        mockMvc.perform(post("/api/aws/connections/initiate")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleArn\":\"arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connectionId").value(15))
                .andExpect(jsonPath("$.roleArn").value("arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole"));
    }

    @Test
    void initiateRejectsInvalidArnWith400() throws Exception {
        when(initiationService.initiate(any(), eq("alice@example.com")))
                .thenThrow(new IllegalArgumentException("Invalid AWS IAM Role ARN."));

        mockMvc.perform(post("/api/aws/connections/initiate")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleArn\":\"arn:aws:iam::123456789012:role/*\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void verifyMapsStsAccessDeniedTo403Not401Or500() throws Exception {
        StsException accessDenied = (StsException) StsException.builder()
                .statusCode(403)
                .awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode("AccessDenied")
                        .errorMessage("User is not authorized to perform: sts:AssumeRole")
                        .build())
                .message("AccessDenied")
                .build();

        when(connectionService.verify(99L, "alice@example.com")).thenThrow(accessDenied);

        mockMvc.perform(post("/api/aws/connections/99/verify").principal(auth))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(containsString("AWS STS denied access")));
    }

    @Test
    void verifyMapsIllegalStateTo409() throws Exception {
        when(connectionService.verify(99L, "alice@example.com"))
                .thenThrow(new IllegalStateException("Only pending connections can be verified"));

        mockMvc.perform(post("/api/aws/connections/99/verify").principal(auth))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }
}
