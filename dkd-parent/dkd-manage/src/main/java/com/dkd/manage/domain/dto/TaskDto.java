package com.dkd.manage.domain.dto;

import com.dkd.manage.domain.Task;
import lombok.Data;

import java.util.List;
@Data
public class TaskDto  {
    private Long createType;
    private String innerCode;
    private Long userId;
    private Long assignorId;
    private Long productTypeId;
    private String desc;
    private List<TaskDetailDto> details;
}
