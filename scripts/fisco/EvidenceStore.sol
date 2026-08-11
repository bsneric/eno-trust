// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.8.11;

/// @title EvidenceStore - EDC 连接器可信存证合约
/// @notice 将数据交换关键事件（合约协商、传输完成等）的 SM3 摘要与元数据写入链上，
///         提供防篡改、可验证的证据。部署编译参数必须为 evmVersion=istanbul（禁用 PUSH0）。
contract EvidenceStore {
    struct Evidence {
        string meta;          // 事件元数据 JSON（assetId、参与者、状态等）
        address submitter;    // 提交者（连接器链上账户）
        uint256 timestamp;    // 提交时间（秒）
        uint256 blockNumber;  // 上链区块号
    }

    mapping(bytes32 => Evidence) private evidences;
    mapping(bytes32 => bool) private exists;
    bytes32[] private allHashes;

    event EvidenceStored(bytes32 indexed evidenceHash, address submitter, uint256 timestamp, uint256 blockNumber);

    /// @notice 存证：evidenceHash 为 SM3 摘要（32 字节）
    function store(bytes32 evidenceHash, string calldata meta) external returns (uint256 blockNumber) {
        require(!exists[evidenceHash], "evidence already exists");
        evidences[evidenceHash] = Evidence(meta, msg.sender, block.timestamp, block.number);
        exists[evidenceHash] = true;
        allHashes.push(evidenceHash);
        emit EvidenceStored(evidenceHash, msg.sender, block.timestamp, block.number);
        return block.number;
    }

    /// @notice 查询某条证据
    function getEvidence(bytes32 evidenceHash) external view returns (
        string memory meta,
        address submitter,
        uint256 timestamp,
        uint256 blockNumber
    ) {
        require(exists[evidenceHash], "evidence not found");
        Evidence storage e = evidences[evidenceHash];
        return (e.meta, e.submitter, e.timestamp, e.blockNumber);
    }

    /// @notice 证据是否存在
    function existsEvidence(bytes32 evidenceHash) external view returns (bool) {
        return exists[evidenceHash];
    }

    /// @notice 已存证条目数（演示/监控用）
    function count() external view returns (uint256) {
        return allHashes.length;
    }
}
