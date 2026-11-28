
import java.io.File;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/**
 *
 * @author diogo
 */

public class TransferenciaServidor extends Transferencia{

    private String[] pedido;
    private String endereco;

    //recebe o socket novo e o endereco do cliente
    public TransferenciaServidor(DatagramSocket socket, InetAddress ip, int porta, int id, String[] pedido){
        super(socket, ip, porta, id);
        this.pedido = pedido;
        this.endereco = ip.getHostAddress() + ":" + porta;
    }

    //grava no log do servidor
    protected void log(String operacao, String status, String detalhes){
        Servidor.log(endereco, operacao, status, "transf " + id + ": " + detalhes);
    }

    public void run(){
        try{
            if(pedido[0].equals("UPLOAD")){
                receberUpload();
            }else{
                enviarDownload();
            }
        }catch(Exception e){
            log(pedido[0], "ERRO", e.getMessage());
        }
        //fecha o socket da transferencia
        socket.close();
    }

    private void receberUpload() throws IOException{
        String nome = new File(pedido[1]).getName();
        int nFragmentos = Integer.parseInt(pedido[3]);
        //cria o arquivo na pasta
        File arquivo = Servidor.novoArquivo(nome);
        log("UPLOAD", "INICIO", nome + " (" + pedido[2] + " bytes, " + nFragmentos + " fragmentos)");
        if(!arquivo.getName().equals(nome)){
            log("UPLOAD", "RENOMEADO", nome + " ja existia, vai ser salvo como " + arquivo.getName());
        }
        try{
            // se o hash nao bater apaga o arquivo
            if(!receberArquivo(arquivo, nFragmentos, pedido[4], null)){
                arquivo.delete();
                log("UPLOAD", "ERRO", nome + " chegou corrompido");
                return;
            }
        }catch(IOException e){
            arquivo.delete();
            //apaga arquivos q nao foram transmitidos completamente
            throw e;
        }
        log("UPLOAD", "OK", arquivo.getName() + " salvo");
        //mostra os clientes q tem arquivo novo
        Servidor.enviarUpdateList();
    }

    private void enviarDownload() throws IOException{
        File arquivo = new File(Servidor.pasta, new File(pedido[1]).getName());
        int nFragmentos = Protocolo.numFragmentos(arquivo.length());
        log("DOWNLOAD", "INICIO", arquivo.getName() + " (" + arquivo.length() + " bytes, " + nFragmentos + " fragmentos)");
        //espera o cliente confirmar o META nessa porta
        socket.setSoTimeout(Protocolo.TIMEOUT * Protocolo.MAX_TENTATIVAS);
        socket.receive(new DatagramPacket(new byte[100], 100));

        //manda o arquivo em fragmento
        enviarArquivo(arquivo, nFragmentos);
        log("DOWNLOAD", "OK", arquivo.getName() + " enviado");
    }
}
