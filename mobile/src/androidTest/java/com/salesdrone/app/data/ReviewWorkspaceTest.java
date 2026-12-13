package com.salesdrone.app.data;

import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.util.Base64;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.Assert.*;

/** Exercise the packaged offline backend on Android with a private, disposable installation. */
public final class ReviewWorkspaceTest {
    private ReviewEngine engine;
    private JSONObject reply(String method,String path,JSONObject body,String key) throws Exception {
        return engine.exchange(method,Uri.parse("review://local"+path),
                body==null?null:body.toString().getBytes(StandardCharsets.UTF_8),"application/json",key);
    }
    private JSONObject call(String method,String path,JSONObject body) throws Exception {
        var response=reply(method,path,body,UUID.randomUUID().toString());
        assertEquals(path+" "+response.optJSONObject("body").optString("error"),200,response.getInt("status"));
        return response.getJSONObject("body");
    }
    @Test public void installedBackendSavesRestoresAndSeparatesReviewRecords() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File folder=new File(app.getCacheDir(),"review-test-"+UUID.randomUUID());
        assertTrue(folder.mkdir());
        Context isolated=new ContextWrapper(app){@Override public File getNoBackupFilesDir(){return folder;}};
        engine=new ReviewEngine(isolated);
        try {
            JSONObject me=call("GET","/me",null);
            assertEquals("review-owner",me.getJSONObject("identity").getString("uid"));
            assertTrue(me.getBoolean("emailBeta"));
            for(WorkspaceTool tool:WorkspaceTool.values())assertTrue(tool.name(),tool.available(me,false));
            for(String page:new String[]{"/dashboard","/team","/field-options","/scoring-settings","/ai-settings",
                    "/lead-research-settings","/lead-assistant/index","/email/settings","/email/beta/settings",
                    "/lead-data-reset","/devices","/personal-access-tokens","/members","/invitations","/imports","/archived-leads"})
                call("GET",page,null);
            var lead=call("POST","/leads",new JSONObject().put("name","Jamie Review").put("company","Example Studio")
                    .put("email","jamie@example.test").put("phone","+12025550189").put("enquiryDate","2026-12-10"));
            String path="/leads/"+lead.getString("id");
            var original=call("GET",path,null);
            assertTrue(original.has("avatarId") && original.isNull("avatarId"));
            String avatarKey=UUID.randomUUID().toString();
            var change=new JSONObject().put("avatarId","sd-04").put("expectedVersion",original.getInt("version"));
            var updated=reply("PATCH",path,change,avatarKey);
            assertEquals(200,updated.getInt("status"));
            assertEquals("sd-04",updated.getJSONObject("body").getString("avatarId"));
            assertEquals(200,reply("PATCH",path,change,avatarKey).getInt("status"));
            assertEquals(409,reply("PATCH",path,change,UUID.randomUUID().toString()).getInt("status"));
            var chosen=call("GET",path,null);
            assertEquals(original.getInt("version")+1,chosen.getInt("version"));
            assertEquals("sd-04",chosen.getString("avatarId"));
            var note=new JSONObject().put("type","note").put("notes","Review comment saved on device")
                    .put("expectedVersion",chosen.getInt("version"));
            String key=UUID.randomUUID().toString();
            assertEquals(200,reply("POST",path+"/activities",note,key).getInt("status"));
            assertEquals(200,reply("POST",path+"/activities",note,key).getInt("status"));
            assertEquals(409,reply("POST",path+"/activities",note,UUID.randomUUID().toString()).getInt("status"));
            var bytes="A fictional review attachment.".getBytes(StandardCharsets.UTF_8);
            var file=call("POST",path+"/attachments",new JSONObject().put("name","review.txt").put("size",bytes.length).put("contentType","text/plain"));
            var uri=Uri.parse("review://local"+path+"/attachments/"+file.getString("id")+"/content");
            var uploaded = engine.exchange("PUT",uri,bytes,"application/octet-stream",null);
            assertEquals(uploaded.toString(),200,uploaded.getInt("status"));
            var mail=call("POST","/email/threads",new JSONObject().put("leadId",lead.getString("id")).put("subject","Follow-up").put("body","Review the attached sample."));
            assertTrue(call("GET","/email/threads",null).getJSONArray("items").length()>=2);
            var thread=call("GET","/email/threads/"+mail.getString("threadId"),null);
            assertTrue("Local mailbox reply",thread.toString().contains("local review mailbox reply"));
            exerciseAdminTools(lead.getString("id"));
            long size=folder.listFiles()[0].length();assertTrue(size>0);
            engine.close();
            engine=new ReviewEngine(isolated);
            assertTrue(call("GET",path+"/activities",null).getJSONArray("items").toString().contains("Review comment saved on device"));
            assertArrayEquals(bytes,Base64.decode(engine.exchange("GET",uri,null,"application/octet-stream",null).getString("bytes"),Base64.DEFAULT));
            var stored=call("GET",path,null);
            assertEquals("sd-04",stored.getString("avatarId"));
            var reset=call("PATCH",path,new JSONObject().put("avatarId",JSONObject.NULL)
                    .put("expectedVersion",stored.getInt("version")));
            assertTrue(reset.has("avatarId") && reset.isNull("avatarId"));
            assertTrue(call("GET",path,null).isNull("avatarId"));
            call("POST",path+"/archive",new JSONObject().put("expectedVersion",reset.getInt("version")));
            assertTrue(call("GET","/archived-leads",null).getJSONArray("items").toString().contains(lead.getString("id")));
        } finally {engine.reset();folder.delete();}
    }
    private void exerciseAdminTools(String lead) throws Exception {
        var members=call("GET","/members",null).getJSONArray("items");
        assertTrue(members.length()>=2);
        var token=reply("POST","/personal-access-tokens",new JSONObject().put("name","Review integration")
                .put("scopes",new org.json.JSONArray().put("leads:read")).put("expiresInDays",30),null);
        assertEquals(token.toString(),200,token.getInt("status"));
        assertTrue(token.getJSONObject("body").has("token"));
        String device=UUID.randomUUID().toString();
        call("POST","/devices",new JSONObject().put("id",device).put("token","local-review-device-"+device).put("label","Review phone"));
        var delivery=reply("POST","/devices/"+device+"/test",new JSONObject(),null);
        assertEquals(1,delivery.getJSONArray("notices").length());
        call("DELETE","/devices/"+device,null);
        var scan=call("POST","/lead-hygiene/scans",new JSONObject());
        assertEquals("Completed",call("GET","/lead-hygiene/scans/"+scan.getString("id"),null).getString("status"));
        var conversation=call("POST","/lead-assistant/conversations",new JSONObject());
        var question=call("POST","/lead-assistant/conversations/"+conversation.getString("id")+"/questions",
                new JSONObject().put("question","How many leads are in my workspace?"));
        var answer=call("GET","/lead-assistant/requests/"+question.getString("id"),null);
        assertEquals(answer.toString(),"Completed",answer.getString("status"));
        assertEquals("Ready",call("POST","/dashboard/insights",new JSONObject()).getString("status"));
        call("POST","/leads/"+lead+"/score/refresh",new JSONObject());
        var row=new JSONObject().put("name","Jordan Workbook").put("phone","+12025550185").put("enquiryDate","2026-12-10");
        var job=call("POST","/imports/preview",new JSONObject().put("reviewed",true).put("filename","review.csv")
                .put("sheet","CSV").put("rows",new org.json.JSONArray().put(row)));
        String route="/imports/"+job.getString("id");
        for (int i=0;i<8 && !job.optString("status").equals("Completed");i++) {
            String step=job.optString("status").equals("Preparing")?"plan":job.optInt("reviewOffset")<job.optInt("total")?"review":"commit";
            job=call("POST",route+"/"+step,new JSONObject().put("expectedVersion",job.getInt("version")));
        }
        assertEquals(job.toString(),"Completed",job.getString("status"));
        assertEquals(1,job.getInt("imported"));
    }
}
