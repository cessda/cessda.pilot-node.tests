package eu.cessda.pilotnode;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

/** The status of a job that was started. */
@SpringBootTest(properties = "dashboard.data-dir=target/job-status-test")
@AutoConfigureMockMvc
class JobStatusTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theStatusOfAStartedJobIsReturnedAndNotCached() throws Exception {
        // A strict run for a node with no endpoint report needs no network.
        String job = mockMvc.perform(post("/api/run/service-uptime").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"node\":\"NoSuchNode\",\"mode\":\"strict\"}"))
                .andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(job, "$.jobId");

        mockMvc.perform(get("/api/run/{jobId}/status", jobId))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.jobId").value(jobId));
    }
}
