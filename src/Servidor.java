
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;

/**
 *
 * @author diogo
 */
public class Servidor {

    //socket principal, onde chegam os pedidos dos clientes
    public static DatagramSocket socket;
    public static File pasta = new File("arquivos");
    private static ArrayList<InetSocketAddress> clientes = new ArrayList<>();

    //id da proxima transferencia
    private static int proximoId = 1;

    public static void main(String[] args) {
        try{
            pasta.mkdirs();
            //abre o socket UDP na porta 1500
            socket = new DatagramSocket(Protocolo.PORTA);
            System.out.println("server iniciado");
            log("0.0.0.0:" + Protocolo.PORTA, "INICIO", "OK", "pasta " + pasta.getAbsolutePath());
            byte[] buffer = new byte[Protocolo.TAM_BUFFER];
            //fica recebendo pacotes pra sempre
            while(true){

                DatagramPacket pacote = new DatagramPacket(buffer, buffer.length);
                //espera chegar um pacote- bloqueante
                socket.receive(pacote);
                tratarPacote(pacote);
            }
        }catch(IOException e){
            System.out.println("erro no servidor: " + e.getMessage());
        }
    }

    //ve qual comando chegou e responde
    public static void tratarPacote(DatagramPacket pacote){
        String endereco = pacote.getAddress().getHostAddress() + ":" + pacote.getPort();
        String[] campos = Protocolo.cabecalho(pacote).split("\\|");
        try{
            if(campos[0].equals("REGISTER")){
                //guarda o cliente na lista e responde ACK
                registrar(new InetSocketAddress(pacote.getAddress(), pacote.getPort()), campos[1]);
                responder(pacote, "ACK|REGISTER");

            }else if(campos[0].equals("LIST")){
                //manda a lista de arquivos
                responder(pacote, "LIST" + listaArquivos());

            }else if(campos[0].equals("UPLOAD")){
                //cada transferencia tem uma thread e um socket proprio numa porta temporaria q ta sem uso
                DatagramSocket socketTransf = new DatagramSocket();
                int id = proximoId++;
                new TransferenciaServidor(socketTransf, pacote.getAddress(), pacote.getPort(), id, campos).start();
                responder(pacote, "ACK|UPLOAD|" + id + "|" + socketTransf.getLocalPort());

            }else if(campos[0].equals("DOWNLOAD")){
                //se o arquivo nao existe aparece erro 404
                File arquivo = new File(pasta, new File(campos[1]).getName());
                if(!arquivo.isFile()){
                    log(endereco, "DOWNLOAD", "ERRO", "arquivo inexistente: " + campos[1]);
                    responder(pacote, "ERROR|404|Arquivo inexistente: " + campos[1]);
                }else{
                    DatagramSocket socketTransf = new DatagramSocket();
                    int id = proximoId++;
                    new TransferenciaServidor(socketTransf, pacote.getAddress(), pacote.getPort(), id, campos).start();
                    //manda os dados do arquivo e a porta da transferencia
                    responder(pacote, "META|" + id + "|" + arquivo.getName() + "|" + arquivo.length() + "|"
                            + Protocolo.numFragmentos(arquivo.length()) + "|" + Protocolo.md5(arquivo) + "|" + socketTransf.getLocalPort());
                }
            }else{
                log(endereco, "ERROR", "ERRO", "comando desconhecido: " + campos[0]);
                responder(pacote, "ERROR|400|Comando desconhecido");
            }
        }catch(Exception e){
            log(endereco, campos[0], "ERRO", "pedido invalido: " + e);
            responder(pacote, "ERROR|400|Pedido invalido");
        }
    }

    //manda uma resposta pra quem fez o pedido
    public static void responder(DatagramPacket pedido, String texto){
        try{
            byte[] dados = Protocolo.montar(texto);
            socket.send(new DatagramPacket(dados, dados.length, pedido.getAddress(), pedido.getPort()));
        }catch(IOException e){
            System.out.println("erro ao responder: " + e.getMessage());
        }
    }

    //monta a lista de arquivos da pasta
    public static String listaArquivos(){
        String lista = "";
        File[] arquivos = pasta.listFiles();
        if(arquivos != null){
            Arrays.sort(arquivos);
            for(File f : arquivos){
                if(f.isFile()){
                    lista += "|" + f.getName();
                }
            }
        }
        return lista;
    }

    //adiciona o cliente na lista usando synchronized pq varias threads usam a lista
    public static synchronized void registrar(InetSocketAddress cliente, String id){
        if(!clientes.contains(cliente)){
            clientes.add(cliente);
            log(cliente.getAddress().getHostAddress() + ":" + cliente.getPort(), "REGISTER", "OK", "cliente " + id + " conectado");
        }
    }

    //manda a lista atualizada pra todos os clientes registrados
    public static synchronized void enviarUpdateList(){
        byte[] dados = Protocolo.montar("UPDATE_LIST" + listaArquivos());
        for(InetSocketAddress cliente : clientes){
            String endereco = cliente.getAddress().getHostAddress() + ":" + cliente.getPort();
            try{
                socket.send(new DatagramPacket(dados, dados.length, cliente));
                log(endereco, "UPDATE_LIST", "OK", "lista enviada");
            }catch(IOException e){
                log(endereco, "UPDATE_LIST", "ERRO", e.getMessage());
            }
        }
    }

    //cria o arquivo do upload mas se o nome ja existe vira nome(1)
    public static synchronized File novoArquivo(String nome) throws IOException{
        String base = nome;
        String extensao = "";
        int ponto = nome.lastIndexOf('.');
        if(ponto > 0){
            base = nome.substring(0, ponto);
            extensao = nome.substring(ponto);
        }
        File destino = new File(pasta, nome);
        int i = 1;
        //procura um nome livre
        while(destino.exists()){
            destino = new File(pasta, base + "(" + i + ")" + extensao);
            i++;
        }
        destino.createNewFile();
        return destino;
    }
    //escreve no log do servidor
    public static synchronized void log(String endereco, String operacao, String status, String detalhes){
        String data = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        String linha = "[" + data + "] [" + endereco + "] [" + operacao + "] [" + status + "] " + detalhes;
        System.out.println(linha);
        try{
            FileWriter arquivo = new FileWriter("log_servidor.txt", true);
            arquivo.write(linha + System.lineSeparator());
            arquivo.close();
        }catch(IOException e){
            System.out.println("Erro ao gravar log: " + e.getMessage());
        }
    }
}
