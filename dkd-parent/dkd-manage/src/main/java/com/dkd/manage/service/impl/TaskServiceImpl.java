package com.dkd.manage.service.impl;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.dkd.common.constant.DkdContants;
import com.dkd.common.exception.ServiceException;
import com.dkd.common.utils.DateUtils;
import com.dkd.manage.domain.Emp;
import com.dkd.manage.domain.TaskDetails;
import com.dkd.manage.domain.VendingMachine;
import com.dkd.manage.domain.dto.TaskDetailDto;
import com.dkd.manage.domain.dto.TaskDto;
import com.dkd.manage.domain.vo.TaskVo;
import com.dkd.manage.service.IEmpService;
import com.dkd.manage.service.ITaskDetailsService;
import com.dkd.manage.service.IVendingMachineService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import com.dkd.manage.mapper.TaskMapper;
import com.dkd.manage.domain.Task;
import com.dkd.manage.service.ITaskService;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工单Service业务层处理
 * 
 * @author antle
 * @date 2025-04-23
 */
@Service
public class TaskServiceImpl implements ITaskService 
{
    @Autowired
    private TaskMapper taskMapper;
    @Autowired
    private IVendingMachineService vendingMachineService;
    @Autowired
    private IEmpService empService;
    @Autowired
    private RedisTemplate redisTemplate;
    @Autowired
    private ITaskDetailsService taskDetailsService;

    /**
     * 查询工单
     * 
     * @param taskId 工单主键
     * @return 工单
     */
    @Override
    public Task selectTaskByTaskId(Long taskId)
    {
        return taskMapper.selectTaskByTaskId(taskId);
    }

    /**
     * 查询工单列表
     * 
     * @param task 工单
     * @return 工单
     */
    @Override
    public List<Task> selectTaskList(Task task)
    {
        return taskMapper.selectTaskList(task);
    }

    /**
     * 新增工单
     * 
     * @param task 工单
     * @return 结果
     */
    @Override
    public int insertTask(Task task)
    {
        task.setCreateTime(DateUtils.getNowDate());
        return taskMapper.insertTask(task);
    }

    /**
     * 修改工单
     * 
     * @param task 工单
     * @return 结果
     */
    @Override
    public int updateTask(Task task)
    {
        task.setUpdateTime(DateUtils.getNowDate());
        return taskMapper.updateTask(task);
    }

    /**
     * 批量删除工单
     * 
     * @param taskIds 需要删除的工单主键
     * @return 结果
     */
    @Override
    public int deleteTaskByTaskIds(Long[] taskIds)
    {
        return taskMapper.deleteTaskByTaskIds(taskIds);
    }

    /**
     * 删除工单信息
     * 
     * @param taskId 工单主键
     * @return 结果
     */
    @Override
    public int deleteTaskByTaskId(Long taskId)
    {
        return taskMapper.deleteTaskByTaskId(taskId);
    }

    @Override
    public List<TaskVo> selectTaskVoList(Task task) {
       return taskMapper.selectTaskVoList(task);
    }

    @Transactional
    @Override
    public int insertTaskDto(TaskDto taskDto) {
        // 查询售货机是否存在
        VendingMachine vm = vendingMachineService.selectVendingMachineByInnerCode(taskDto.getInnerCode());
        if (vm == null){
            throw new ServiceException("设备不存在");
        }
        //校验售货机状态与工单类型是否匹配
        checkCreateTask(vm.getVmStatus(),taskDto.getProductTypeId());
        //检查设备是否有未完成的同类型工单
       hasTask(taskDto);
       // 校验工单创建人是否存在
        Emp emp = empService.selectEmpById(taskDto.getUserId());
        if (emp == null){
            throw new ServiceException("工单创建人不存在");
        }
        //校验员工区域是否与工单创建人区域匹配
        if (!emp.getRegionId().equals(vm.getRegionId())){
            throw new ServiceException("工单创建人区域与售货机区域不匹配");
        }
        //dto转换为task对象
        Task task = new Task();
        BeanUtils.copyProperties(taskDto,task);
        task.setTaskStatus(DkdContants.TASK_STATUS_CREATE);
        task.setUserName(emp.getUserName());
        task.setAddr(vm.getAddr());
        task.setRegionId(vm.getRegionId());
        task.setCreateTime(DateUtils.getNowDate());
        task.setTaskCode(getTaskNo());
        int taskResult = taskMapper.insertTask(task);
        //判断是否为补货工单
        if (taskDto.getProductTypeId().equals(DkdContants.TASK_TYPE_SUPPLY)){
            //获取补货工单详情对象集合
            List<TaskDetailDto> details = taskDto.getDetails();
            if (CollUtil.isEmpty(details)) {
                throw new ServiceException("补货工单详情不能为空");
            }
            List<TaskDetails> taskDetailsList = details.stream().map(dto -> {
                TaskDetails taskDetails = new TaskDetails();
                BeanUtils.copyProperties(dto, taskDetails);
                taskDetails.setTaskId(task.getTaskId());
                return taskDetails;
            }).collect(Collectors.toList());
            //批量插入工单详情
            taskDetailsService.insertTaskDetailsBatch(taskDetailsList);
        }
        return taskResult;
    }

    @Override
    public int cancelTask(Task task) {
        Task taskDb = taskMapper.selectTaskByTaskId(task.getTaskId());
        if (taskDb.getTaskStatus().equals(DkdContants.TASK_STATUS_CANCEL)){
            throw new ServiceException("工单已取消");
        }
        if (taskDb.getTaskStatus().equals(DkdContants.TASK_STATUS_FINISH)){
            throw new ServiceException("工单已完成");
        }
        task.setTaskStatus(DkdContants.TASK_STATUS_CANCEL);
        task.setUpdateTime(DateUtils.getNowDate());

        return taskMapper.updateTask(task);
    }

    //通过redis完成工单编号
    private String getTaskNo(){
        //获取当前日期并格式化为yyyyMMdd格式
        String date = DateUtils.getDate().replaceAll("-","");
        //根据日期生产redis的键
        String key = "dkd.task.code"+date;
        if(!redisTemplate.hasKey(key)){
            //如果key不存在,设置redis的值为1,并设置过期时间为1天
            redisTemplate.opsForValue().set(key,1, Duration.ofDays(1));
            //返回工单编号
            return date+"0001";
        }
        //如果存在键,则将redis的值+1,并返回工单编号
        return date + StrUtil.padPre(redisTemplate.opsForValue().increment(key).toString(),4,"0");
    }

    //检查设备是否有未完成的同类型工单
    private void hasTask(TaskDto taskDto){
        //创建task条件对象,并设置设备编号和工单类型,以及工单状态为进行时
        Task task = new Task();
        task.setInnerCode(taskDto.getInnerCode());
        task.setProductTypeId(taskDto.getProductTypeId());
        task.setTaskStatus(DkdContants.TASK_STATUS_PROGRESS);
        //调用taskMapper查询是否有未完成的工单
        List<Task> taskList = taskMapper.selectTaskList(task);
        if (taskList != null && taskList.size() > 0){
            throw new ServiceException("设备存在未完成的工单,不能重复创建");
        }
    }


    //校验售货机状态与工单类型是否匹配
    private void checkCreateTask(Long vmStatus,Long productTypeId){
        //投放工单,设备运行,异常
        if (vmStatus == DkdContants.VM_STATUS_RUNNING && productTypeId == DkdContants.TASK_TYPE_DEPLOY){
            throw new ServiceException("设备运行中,不能创建投放工单");
        }
        //维修工单,设备不在运行,异常
        if (vmStatus != DkdContants.VM_STATUS_RUNNING && productTypeId == DkdContants.TASK_TYPE_REPAIR){
            throw new ServiceException("设备不在运行中,不能创建维修工单");
        }
        //补货工单,设备不在运行,异常
        if (vmStatus != DkdContants.VM_STATUS_RUNNING && productTypeId == DkdContants.TASK_TYPE_SUPPLY){
            throw new ServiceException(
                    "设备不在运行中,不能创建补货工单"
            );
        }
        //撤机工单,设备不在运行,异常
        if (vmStatus != DkdContants.VM_STATUS_RUNNING && productTypeId == DkdContants.TASK_TYPE_REVOKE){
            throw new ServiceException(
                    "设备不在运行中,不能创建撤机工单");
        }
    }
}
