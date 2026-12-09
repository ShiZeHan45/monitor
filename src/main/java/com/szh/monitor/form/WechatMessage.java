package com.szh.monitor.form;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

@Data
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class WechatMessage {
    private String msgtype;
    private Text text;
    private Text markdown;

    @Data
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public static class Text {
        private String content;

        //text消息@的userid列表
        @JsonProperty("mentioned_list")
        private List<String> mentionedList;

        //text消息@的手机号列表
        @JsonProperty("mentioned_mobile_list")
        private List<String> mentionedMobileList;

        public Text(String content) {
            this.content = content;
        }
    }
}
