package com.enotrust.contract.model;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * 约束条件（数字合约技术要求 附录 B 表 B.5 第 6 项 constraints）。
 *
 * <p>约束运算符字典为标准表 A.5.1：01 等于、02 大于、03 大于或等于、04 包含部分、
 * 05 属于实例、06 全部属于、07 任意属于、08 不属于、09 属于部分、10 小于、
 * 11 小于或等于、12 不等于。</p>
 */
public class Constraint {

    private String constraintName;

    private String constraintOperator;

    private String constraintValue;

    /** 标准 7.1 附近字段拼写错误 ctrlInstructiontId（多一个 t），保留别名。 */
    @JsonAlias("ctrlInstructiontId")
    private String ctrlInstructionId;

    /** 标准拼写错误 dscription（缺 e），保留别名。 */
    @JsonAlias("dscription")
    private String description;

    public String getConstraintName() {
        return constraintName;
    }

    public void setConstraintName(String constraintName) {
        this.constraintName = constraintName;
    }

    public String getConstraintOperator() {
        return constraintOperator;
    }

    public void setConstraintOperator(String constraintOperator) {
        this.constraintOperator = constraintOperator;
    }

    public String getConstraintValue() {
        return constraintValue;
    }

    public void setConstraintValue(String constraintValue) {
        this.constraintValue = constraintValue;
    }

    public String getCtrlInstructionId() {
        return ctrlInstructionId;
    }

    public void setCtrlInstructionId(String ctrlInstructionId) {
        this.ctrlInstructionId = ctrlInstructionId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
