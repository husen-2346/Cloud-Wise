# CloudWise: Development Progress

> **AI-Powered Multi-Cloud Cost Optimization Platform**

| | |
|---|---|
| **Repository** | [husen-2346/Cloud-Wise](https://github.com/husen-2346/Cloud-Wise) |
| **Current stage** | Initial application completed; advanced development pending |
| **Last updated** | 8 November 2026 |

**Contents**

1. [Project Overview](#1-project-overview)
2. [Technology Stack](#2-technology-stack)
3. [Completed Development](#3-completed-development)
4. [Research and Algorithm Decisions](#4-research-and-algorithm-decisions)
5. [Pending Development](#5-pending-development)
6. [Current Limitations](#6-current-limitations)
7. [Development Roadmap](#7-development-roadmap)
8. [Progress Tracking Rules](#8-progress-tracking-rules)

---

## 1. Project Overview

CloudWise is a unified platform for monitoring, analyzing, forecasting and optimizing cloud expenditure across **AWS** and **Microsoft Azure**.

**Goals**

- Connect users' cloud accounts securely
- Collect billing, resource inventory and utilization data
- Normalize data from multiple cloud providers
- Detect unusual cloud expenditure
- Forecast future cloud costs
- Identify resource optimization opportunities
- Estimate potential savings using evidence-based calculations
- Generate AI-assisted explanations and recommendations
- Present results through a unified dashboard

---

## 2. Technology Stack

| Component | Technology | Status |
|---|---|---|
| Frontend | React, TypeScript, Vite | Implemented |
| Styling | Tailwind CSS | Implemented |
| Backend | Java, Spring Boot | Implemented |
| Authentication | Spring Security, JWT | Implemented |
| Database | PostgreSQL, Spring Data JPA | Initial integration |
| Cloud integration | AWS SDK for Java 2.x | Initial integration |
| AI integration | OpenRouter API | Implemented in source |
| Build tool | Maven | Configured |
| Azure integration | Azure SDK / APIs | Planned |
| Analytics engine | Java or Python | Architecture not finalized |

---

## 3. Completed Development

| # | Module | Status |
|---|---|---|
| 1 | Frontend Foundation | Implemented in source |
| 2 | Backend Foundation | Implemented in source |
| 3 | User Authentication | Implemented; runtime verification pending |
| 4 | Initial AWS Integration | Implemented; live verification pending |
| 5 | AI Explanation Integration | Implemented; live API verification pending |
| 6 | Initial Analysis Dashboard | Implemented in source |

### Module 1: Frontend Foundation

- React app created with Vite and TypeScript
- Login and registration pages
- Main dashboard
- AWS connection and analysis interface
- Analysis history and report presentation
- Settings interface
- Frontend API service layer

### Module 2: Backend Foundation

- Spring Boot backend established
- Maven project configuration
- Packages organized into authentication, AWS and AI
- REST API architecture

### Module 3: User Authentication

- Registration and login endpoints
- BCrypt password hashing
- JWT generation and validation
- Protected API configuration
- Current-user endpoint
- PostgreSQL user persistence

### Module 4: Initial AWS Integration

- AWS SDK for Java 2.x integrated
- Local AWS profile configured
- STS identity verification
- EC2 instance discovery
- EBS volume discovery
- Inventory exposed through backend REST endpoints

> **Limitation:** Uses a local AWS profile. Customer-specific IAM role assumption (STS AssumeRole) is not yet implemented.

### Module 5: AI Explanation Integration

- OpenRouter API integration
- AI explanation endpoint
- Cloud resource findings passed to the AI service
- Prompt restrictions to prevent fabricated costs, utilization metrics and savings

> **Limitation:** The AI explains supplied findings. It is not the numerical analytics or optimization engine.

### Module 6: Initial Analysis Dashboard

- AWS resource inventory displayed
- Potential unattached EBS volumes identified
- Analysis results shown on the dashboard
- AI explanation integrated into the analysis workflow
- Sample reports and live analysis distinguished in the UI

---

## 4. Research and Algorithm Decisions

| Algorithm | Purpose | Decision | Status |
|---|---|---|---|
| Rolling Median + MAD | Anomaly detection | Must keep | Not implemented |
| Seasonal Naive | Baseline forecasting | Must keep | Not implemented |
| Holt-Winters | Time-series forecasting | Must keep | Not implemented |
| Rule-Based Optimization | Evidence-based recommendations | Must keep | Not implemented |

### Intended pipeline

1. Collect and normalize cloud cost and utilization data
2. Detect anomalies with Rolling Median + MAD
3. Forecast baseline with Seasonal Naive
4. Forecast trend and seasonality with Holt-Winters
5. Generate recommendations with rule-based optimization
6. Explain findings with the LLM, using supplied evidence only

### Evaluation plan

| Area | Approach |
|---|---|
| Forecasting | Seasonal Naive is the baseline for Holt-Winters; measured with MAE and RMSE |
| Anomaly detection | Precision, recall, F1-score, false-positive rate |
| Savings | Must be supported by pricing and resource evidence |
| LLM output | Must not invent numerical results |

---

## 5. Pending Development

| Module | Required Work | Status |
|---|---|---|
| Technical audit | Document actual architecture and implementation | Pending |
| AWS authentication | Customer IAM role connection via STS AssumeRole | Pending |
| AWS billing | Billing/cost retrieval | Pending |
| AWS utilization | CloudWatch metrics | Pending |
| Azure integration | Authentication and data retrieval | Pending |
| Data normalization | Common multi-cloud data model | Pending |
| Database expansion | Cloud connections, cost data, analyses, recommendations | Pending |
| Anomaly detection | Rolling Median + MAD | Pending |
| Forecasting | Seasonal Naive | Pending |
| Advanced forecasting | Holt-Winters | Pending |
| Optimization engine | Evidence-based rules | Pending |
| AI explanation | Integrate with computed analytics results | Pending |
| Analysis persistence | Store history in PostgreSQL | Pending |
| Dashboard expansion | Unified multi-cloud analytics | Pending |
| Testing and evaluation | Unit, integration and algorithm tests | Pending |
| Documentation | Final report, diagrams, README | Pending |

---

## 6. Current Limitations

1. AWS integration retrieves resource inventory, not complete billing data.
2. CloudWatch utilization integration is not implemented.
3. Azure integration is not implemented.
4. Customer-specific AWS role assumption is not implemented.
5. The four selected analytics algorithms are not implemented.
6. No complete evidence-based optimization engine exists yet.
7. Persistent analysis history is not established.
8. The final analytics architecture (including the Java/Python boundary) is undecided.

---

## 7. Development Roadmap

1. Complete technical audit of existing source code
2. Finalize architecture and database design
3. Implement secure AWS customer-account connections
4. Integrate AWS billing and utilization data
5. Implement Azure integration
6. Build common data normalization and preprocessing
7. Implement and evaluate the four selected algorithms
8. Develop the optimization and savings calculation engine
9. Integrate AI explanations
10. Complete dashboard, reports and persistent history
11. Perform comprehensive testing and evaluation
12. Complete final MCA documentation and presentation

---

## 8. Progress Tracking Rules

- Mark a module **Implemented** only when its code is present.
- Mark a module **Verified** only after tests or execution confirm it works.
- Record important files created or modified.
- Record unresolved bugs and limitations.
- Update this document after every meaningful completed development step.
- Do not claim measured accuracy, savings or performance without experimental evidence.

---

**Current milestone:** Initial application foundation completed; full multi-cloud analytics development pending.

### AWS Account Connection — Verified

- Implemented AWS SDK client configuration using the `cloudwise-readonly` profile.
- Configured STS, EC2, CloudWatch, and Cost Explorer clients.
- Implemented AWS identity service using STS GetCallerIdentity.
- Added authenticated GET `/api/aws/identity` endpoint.
- Verified successful connection to AWS account `748076390893`.
- Confirmed successful assumption of `CloudWiseReadOnlyRole` through the Java AWS SDK.

Status: Implemented and runtime verified.

### EC2 Inventory — Runtime Verified

- Implemented Ec2InstanceResponse DTO.
- Implemented Ec2DiscoveryService using AWS SDK EC2 DescribeInstances.
- Added authenticated GET `/api/aws/instances` endpoint.
- Extracted instance ID, type, state, Name tag, availability zone,
  public IP, private IP, and launch time.
- Successfully retrieved the actual EC2 instance from AWS account
  748076390893.

Status: Implemented and runtime verified.

### CloudWatch CPU Monitoring — Runtime Verified

- Created CloudWatchMetricResponse DTO.
- Implemented CloudWatchService using AWS SDK GetMetricStatistics.
- Added authenticated GET `/api/aws/cloudwatch/cpu` endpoint.
- Retrieved actual EC2 CPUUtilization metrics from AWS CloudWatch.
- Verified 193 datapoints at five-minute intervals.
- Retrieved average and maximum CPU utilization values.

Status: Implemented and runtime verified.

### AWS Cross-Account Connection — Completed

- Configured CloudWise platform IAM identity.
- Created customer-side CloudWiseCustomerRole.
- Configured External ID-based trust relationship.
- Verified cross-account STS AssumeRole using AWS CLI.
- Implemented platform STS client in Spring Boot.
- Implemented CustomerAwsConnectionRequest and Response DTOs.
- Implemented CustomerAwsConnectionService.
- Implemented POST /api/aws/connect.
- Verified customer AWS identity through Postman.
- Confirmed temporary credentials are not exposed in API responses.

Next: Persist AWS connections per authenticated CloudWise user and enable reusable customer credentials.

### Multi-Account AWS Connection — Completed

- Created customer-side IAM role with read-only permissions.
- Configured cross-account trust using External ID.
- Implemented platform STS client.
- Implemented cryptographically secure External ID generation.
- Created AwsConnection JPA entity and repository.
- Linked AWS connections to authenticated CloudWise users.
- Implemented connection initiation endpoint.
- Implemented connection verification endpoint.
- Verified cross-account role assumption through Spring Boot.
- Confirmed customer AWS identity using STS.
- Successfully persisted CONNECTED status in PostgreSQL.

Next:
- Implement reusable temporary credential provider.
- Integrate customer credentials with EC2, EBS and CloudWatch.
- Integrate Cost Explorer using customer credentials.

### CloudWatch Integration — COMPLETED

- Integrated AWS CloudWatch using AWS SDK for Java 2.x.
- Implemented customer-specific CloudWatch access using temporary STS credentials.
- Added CPUUtilization metric retrieval using GetMetricStatistics.
- Configured five-minute aggregation with Average and Maximum statistics.
- Added authenticated endpoint:
  GET /api/aws/connections/{connectionId}/cloudwatch/cpu
- Runtime tested successfully against customer AWS account 024899754500.
- Verified timestamped CPU utilization records returned successfully.

### AWS Resource Discovery and Persistence — COMPLETED

- Implemented EC2 instance discovery using AWS SDK for Java 2.x.
- Implemented EBS volume discovery using AWS SDK for Java 2.x.
- Added PostgreSQL entities and repositories for AWS resources.
- Implemented resource upsert logic using connection ID, resource ID, resource type, and region.
- Added authenticated resource synchronization endpoint:
  POST /api/aws/connections/{connectionId}/sync/resources
- Runtime tested against customer AWS account 024899754500.
- Verified one EC2 instance and one EBS volume persisted in PostgreSQL.
- Repeated synchronization and confirmed no duplicate records were created.

# CloudWise Analytical Engine — Progress Tracker

## Overall Status
- [ ] Analytical engine implementation
- [ ] Backend integration
- [ ] Frontend integration
- [ ] End-to-end testing
- [ ] Deployment

## Phase 1: Data Understanding and Preparation
- [ ] Inspect existing PostgreSQL entities and repositories
- [ ] Verify available AWS cost history
- [ ] Verify CloudWatch metric history
- [ ] Identify data quality issues
- [ ] Define analytical engine input structure

## Phase 2: Anomaly Detection
- [ ] Understand historical baseline
- [ ] Implement Rolling Median
- [ ] Implement Median Absolute Deviation (MAD)
- [ ] Calculate modified Z-scores
- [ ] Handle edge cases
- [ ] Test anomaly detection

## Phase 3: Cost Forecasting
- [ ] Understand time-series forecasting
- [ ] Implement Seasonal Naive forecasting
- [ ] Implement additive Holt-Winters
- [ ] Evaluate forecast accuracy

## Phase 4: Optimization Recommendations
- [ ] Analyze EC2 resources
- [ ] Analyze EBS resources
- [ ] Implement optimization rules
- [ ] Calculate potential savings
- [ ] Validate recommendations

## Phase 5: Evaluation and Testing
- [ ] Test with controlled datasets
- [ ] Evaluate anomaly detection
- [ ] Evaluate forecasting
- [ ] Test edge cases

## Phase 6: Backend and AI Integration
- [ ] Integrate analytical services with Spring Boot
- [ ] Create analysis REST APIs
- [ ] Integrate OpenRouter explanations
- [ ] Verify result accuracy and API responses

## Phase 7: Frontend Integration
- [ ] Connect React dashboard to analysis APIs
- [ ] Display anomalies
- [ ] Display cost forecasts
- [ ] Display optimization recommendations
- [ ] Test complete workflow

## Deployment
- [ ] Select suitable free hosting services
- [ ] Configure production environment variables
- [ ] Deploy PostgreSQL
- [ ] Deploy Spring Boot backend
- [ ] Deploy React frontend
- [ ] Perform production verification

## Working Rules
1. Complete one task at a time.
2. Understand the concept before implementing it.
3. Write and test code manually.
4. Verify each task before proceeding.
5. Update this tracker only when work has actually been completed.

### Anomaly Detection Module — Completed

**Status:** Implemented and test-verified.

- Implemented historical baseline anomaly detection using Rolling Median and Median Absolute Deviation (MAD).
- Added Modified Z-score calculation with a configurable threshold.
- Implemented a currency-aware tolerance fallback for zero-MAD baselines.
- Added validation for duplicate dates, inconsistent currencies, invalid currency codes, and insufficient historical observations.
- Ensured the target observation is excluded from its historical baseline.
- Added severity classification and explanatory messages.
- Verified baseline-window boundaries, current-day exclusion, and severity thresholds.

**Testing:**
- Anomaly detection tests: 18 passed.
- Full backend tests: 24 run, 0 failures, 0 errors, 1 skipped.
- Maven result: `BUILD SUCCESS`.

**Next:** Design the cost forecasting module. Evaluate historical data requirements and forecasting approaches before implementation.