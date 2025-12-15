# Python-Java Live Visualization System

A distributed computing system that enables Java clients to execute Python code remotely for data analysis, visualization, and computational tasks. Features both TCP and secure UDP implementations with support for multiple Java client interfaces.

## 🚀 Features

- **Remote Python Execution**: Execute Python code from Java clients
- **Data Visualization**: Generate and retrieve matplotlib charts
- **Multiple Transport Protocols**:
  - TCP (simple, synchronous)
  - Secure UDP with AES-GCM encryption and fragmentation
- **Multiple Client Interfaces**:
  - JavaFX (modern GUI)
  - Swing (desktop application)
  - Applet (legacy browser support)
- **DataFrame Support**: Load and manipulate CSV files with pandas
- **Real-time Results**: Execute NumPy, Pandas, and Matplotlib commands interactively

## 📋 Requirements

### Python Server
```bash
python >= 3.7
matplotlib
pandas
numpy
cryptography  # for secure UDP server only
```

Install dependencies:
```bash
pip install matplotlib pandas numpy cryptography
```

### Java Client
- Java 8+ (for Swing/Applet)
- Java 11+ (for JavaFX)
- JavaFX SDK (if not bundled with JDK)

## 🔧 Installation

1. **Clone the repository**
```bash
git clone https://github.com/yourusername/python-java-viz.git
cd python-java-viz
```

2. **Install Python dependencies**
```bash
pip install -r requirements.txt
```

3. **Compile Java clients**
```bash
# For base client and Swing
javac BaseClient.java JavaSwingClient.java

# For JavaFX (adjust path to your JavaFX SDK)
javac --module-path /path/to/javafx-sdk/lib --add-modules javafx.controls,javafx.graphics JavaFXClient.java

# For Applet
javac JavaAppletClient.java
```

## 🎯 Usage

### Option 1: TCP Server (Simple)

**Start the server:**
```bash
python server.py
```
Server runs on `127.0.0.1:1234`

**Run Swing client:**
```bash
java JavaSwingClient
```

### Option 2: Secure UDP Server (Encrypted, Fragmented)

**Start the secure server:**
```bash
python server2.py
```
Server runs on `127.0.0.1:12345`

**Run JavaFX client:**
```bash
java --module-path /path/to/javafx-sdk/lib --add-modules javafx.controls,javafx.graphics JavaFXClient
```

### Command Examples

In any client interface, try these commands:

```python
# Basic computation
2 + 2

# NumPy operations
np.array([1,2,3,4]) * 2

# Load CSV data
data.csv

# DataFrame operations
df.head()
df.describe()

# Create visualization
plt.figure()
plt.plot([1,2,3,4], [1,4,2,3])
plt.title('Sample Plot')
plt.xlabel('X-axis')
plt.ylabel('Y-axis')
chart

# Exit
exit()
```

## 🏗️ Architecture

### TCP Implementation (server.py)
- Simple socket-based communication
- Synchronous request-response
- Direct eval/exec execution
- Binary image transfer for charts

### Secure UDP Implementation (server2.py)
- AES-GCM encryption with 256-bit keys
- Fragmentation for large payloads (UDP packet size limits)
- Acknowledgment mechanism for reliability
- Base64 encoding for binary safety
- Automatic fragment reassembly

### Client Implementations

| Client | Use Case | Features |
|--------|----------|----------|
| **JavaSwingClient** | Desktop app | Traditional Swing UI, image display |
| **JavaFXClient** | Modern desktop | Progress bars, async execution, secure UDP |
| **JavaAppletClient** | Browser (legacy) | Web-based, minimal UI |
| **BaseClient** | Library | Reusable communication logic |

## 🔐 Security Features (UDP Implementation)

- **AES-GCM Encryption**: 256-bit key derived from passphrase
- **Nonce-based**: Unique nonce per message prevents replay attacks
- **Authenticated Encryption**: Integrity verification included
- **Configurable Passphrase**: Change `PASSPHRASE` in both server and client

⚠️ **Security Note**: This is a demonstration system. For production use:
- Use certificate-based authentication
- Implement proper key exchange (e.g., Diffie-Hellman)
- Add rate limiting and input validation
- Use DTLS or TLS for transport security
- Never use `eval()`/`exec()` on untrusted input

## 📊 Supported Python Libraries

- **NumPy**: Scientific computing
- **Pandas**: Data manipulation and analysis
- **Matplotlib**: Plotting and visualization

## 🛠️ Configuration

### Server Configuration (server2.py)
```python
BIND_HOST = "127.0.0.1"      # Server address
BIND_PORT = 12345             # Server port
PASSPHRASE = "your-secret"    # Encryption key (change this!)
CHUNK_PAYLOAD_SIZE = 4000     # Fragment size
FRAG_TIMEOUT = 30.0           # Fragment collection timeout
```

### Client Configuration (JavaFXClient.java)
```java
private static final String SERVER_HOST = "127.0.0.1";
private static final int SERVER_PORT = 12345;
private static final String PASSPHRASE = "your-secret";  // Must match server
private static final int CHUNK_PAYLOAD_SIZE = 4000;
```

## 🐛 Troubleshooting

### Connection Refused
- Ensure server is running first
- Check firewall settings
- Verify IP address and port

### Image Not Displaying
- Run `chart` command after creating a plot
- Check if `plot.jpg` is created in working directory
- Verify write permissions

### UDP Packet Loss
- Increase `MAX_RETRIES` in JavaFXClient
- Adjust `UDP_TIMEOUT_MS` for slow networks
- Check network stability

### Encryption Errors
- Ensure passphrases match exactly in client and server
- Check that cryptography library is installed

## 📝 Example Session

```python
# Load data
sales.csv

# Explore
df.head()
df.columns

# Analyze
df['revenue'].sum()
df.groupby('region')['sales'].mean()

# Visualize
plt.figure(figsize=(10,6))
plt.bar(df['product'], df['sales'])
plt.title('Sales by Product')
plt.xticks(rotation=45)
chart
```

## 🙏 Acknowledgments

- Built for educational and research purposes
- Inspired by Jupyter-style remote execution
- Uses standard cryptography and networking libraries

---

**Note**: This is a development/educational tool. For production use, consider:
- Jupyter Notebook with kernel gateway
- Apache Spark with Java API
- gRPC-based services
- REST API with proper authentication
