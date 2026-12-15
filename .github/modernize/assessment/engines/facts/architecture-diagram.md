# Architecture Diagram

This diagram traces the Tonies interface from browser calls through Spring MVC and the background job layer to the Tonie Cloud and Amazon S3 HTTP clients.

## Application Architecture

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
~~~mermaid
flowchart TD
    subgraph Client["Browser and HTMX"]
        Browser["Story page"]
    end
    subgraph Presentation["Spring MVC"]
        Controller["ToniePagesController"]
        Jobs["TonieJobs"]
    end
    subgraph Domain["Tonies Integration"]
        Interface["Tonies interface"]
        Service["ToniesService"]
        Handler["TonieHandler"]
        Request["Apache HttpClient RequestHandler"]
    end
    subgraph External["External Services"]
        Cloud[("Tonie Cloud APIs")]
        Login[("Tonie Login API")]
        S3[("Amazon S3")]
    end

    Browser -->|"GET or POST routes"| Controller
    Controller -->|"Tonies methods"| Interface
    Interface -->|"implementation"| Service
    Service -->|"session and data calls"| Handler
    Handler -->|"HTTP requests"| Request
    Request -->|"login"| Login
    Request -->|"GET POST PATCH DELETE"| Cloud
    Controller -->|"upload job request"| Jobs
    Jobs -->|"checkCapacity and upload"| Interface
    Request -->|"multipart upload"| S3
~~~

### Technology Stack Summary

| Layer | Technology | Version | Purpose |
|---|---|---|---|
| Presentation | Spring MVC | Project-managed | Tonie page routes and form/HTMX actions |
| Background work | TonieJobs | Project-managed | Capacity checks and asynchronous uploads |
| Integration | Tonies and ToniesService | Project-managed | Session, revision, chapter, and upload orchestration |
| HTTP client | Apache HttpClient | Project-managed | Tonie Cloud, login, logout, and S3 calls |
| External API | Tonie Cloud | Remote | Account, households, Creative Tonies, chapters |
| External API | Amazon S3 | Remote | MP3 file upload |

### Data Storage & External Services

Credentials and library state are application concerns, while Tonie state is held remotely by Tonie Cloud. The integration authenticates with the Tonie login endpoint, retrieves households and Creative Tonies, and uploads MP3 files to Amazon S3 before patching the chapter list back to Tonie Cloud.

### Key Architectural Decisions

- Tonie operations are exposed through the Tonies interface and implemented by ToniesService.
- Uploads are executed through TonieJobs and include capacity checks, revision checks, upload, commit, and verification.
- Each connected Tonies operation creates a login session and disconnects it in a finally block.

## Component Relationships

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
~~~mermaid
flowchart LR
    subgraph BrowserRoutes["Browser Routes"]
        cGetTonies["GET /tonies"]
        cGetJobs["GET /tonies/jobs"]
        cSelectTonie["POST /tonies/select-tonie"]
        cDeleteChapter["POST /tonies/delete-chapter"]
        cUpload["POST /tonies/upload"]
    end
    subgraph MvcLayer["Spring MVC"]
        cController["ToniePagesController"]
        cSession["TonieSession"]
    end
    subgraph InterfaceLayer["Tonies Interface"]
        cList["list"]
        cDestination["destination"]
        cCapacity["checkCapacity"]
        cDelete["deleteChapter"]
        cUploadMethod["upload"]
    end
    subgraph JobLayer["Implementation and Jobs"]
        cService["ToniesService"]
        cJob["TonieJobs"]
    end
    subgraph HttpLayer["Tonie HTTP Stack"]
        cHandler["TonieHandler"]
        cRequest["RequestHandler"]
    end
    subgraph RemoteLayer["Remote APIs"]
        cLogin["POST login.tonies.com"]
        cGetHouseholds["GET /v2/households"]
        cGetTonies["GET /v2/households/:h/creativetonies"]
        cPatchTonie["PATCH /v2/households/:h/creativetonies/:t"]
        cFileRequest["POST /v2/file"]
        cS3["POST bxn-toniecloud-prod-upload.s3.amazonaws.com"]
        cLogout["DELETE /v2/sessions"]
    end

    cGetTonies -->|"character list"| cController
    cGetJobs -->|"job fragment"| cController
    cSelectTonie -->|"selected tonie key"| cController
    cDeleteChapter -->|"key revision position"| cController
    cUpload -->|"job request"| cController
    cController -->|"reads selection"| cSession
    cController -->|"list"| cList
    cController -->|"destination"| cDestination
    cController -->|"deleteChapter"| cDelete
    cController -->|"start upload job"| cJob
    cJob -->|"checkCapacity"| cCapacity
    cJob -->|"upload"| cUploadMethod
    cList -->|"implementation"| cService
    cDestination -->|"implementation"| cService
    cCapacity -->|"implementation"| cService
    cDelete -->|"implementation"| cService
    cUploadMethod -->|"implementation"| cService
    cService -->|"login and session"| cHandler
    cHandler -->|"HTTP abstraction"| cRequest
    cRequest -->|"password grant"| cLogin
    cRequest -->|"household lookup"| cGetHouseholds
    cRequest -->|"Creative Tonie lookup"| cGetTonies
    cRequest -->|"chapter commit"| cPatchTonie
    cRequest -->|"create upload request"| cFileRequest
    cRequest -->|"multipart MP3"| cS3
    cRequest -->|"session logout"| cLogout
~~~

### Component Inventory

| Component | Layer | Type | Responsibility |
|---|---|---|---|
| ToniePagesController | Presentation | Spring MVC controller | Maps Tonies browser routes and starts Tonie jobs |
| TonieSession | Presentation | Session model | Keeps selected Tonie, selected audio, and revision state |
| Tonies | Interface | Java interface | Defines list, destination, capacity, delete, and upload operations |
| ToniesService | Implementation | Spring integration service | Authenticates, validates revisions/capacity, and orchestrates mutations |
| TonieJobs | Background work | Job implementation | Runs checkCapacity and upload for a selected library audio |
| TonieHandler | Integration | Tonie API facade | Logs in, loads households and Creative Tonies, and disconnects |
| RequestHandler | Infrastructure | Apache HttpClient client | Executes Tonie login, data, chapter, upload, and logout HTTP calls |
