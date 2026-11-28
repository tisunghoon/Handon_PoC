package handon;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(properties={"HANDON_TOKEN_A=test-key-a","HANDON_TOKEN_B=test-key-b"})
@AutoConfigureMockMvc
class ApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Test void pairThenOfferAndGraspWithRetry() throws Exception {
        String a="Bearer test-key-a",b="Bearer test-key-b";
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/hand").header("Authorization",a)).andExpect(status().isForbidden());
        String raw=mvc.perform(post("/api/invites").header("Authorization",a)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String path="/api/invites/"+json.readTree(raw).get("invite").asText();
        mvc.perform(get(path).header("Authorization",b)).andExpect(jsonPath("$.inviter").value("A"));
        mvc.perform(post(path+"/accept").header("Authorization",b)).andExpect(status().isOk());
        mvc.perform(get("/api/me").header("Authorization",a)).andExpect(jsonPath("$.peer").value("B"));
        String offer=mvc.perform(post("/api/hand/offer").header("Authorization",a)
                .header("Idempotency-Key",UUID.randomUUID()).contentType("application/json").content("{\"baseRevision\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("OFFERED"))
                .andReturn().getResponse().getContentAsString();
        String id=json.readTree(offer).get("handId").asText();
        mvc.perform(get("/api/hand").header("Authorization",b)).andExpect(jsonPath("$.handId").value(id))
                .andExpect(jsonPath("$.state").value("RECEIVED"));
        UUID key=UUID.randomUUID();
        for(int attempt=0;attempt<2;attempt++)
            mvc.perform(post("/api/hand/grasp").header("Authorization",b).header("Idempotency-Key",key)
                .contentType("application/json").content(json.writeValueAsBytes(java.util.Map.of("baseRevision",1,"handId",id))))
                .andExpect(jsonPath("$.state").value("HELD")).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(get("/api/hand").header("Authorization",a)).andExpect(jsonPath("$.state").value("HELD"));
        mvc.perform(put("/api/device").header("Authorization",a).contentType("application/json").content("{\"token\":\"bad\"}"))
                .andExpect(status().isBadRequest());
    }
}
